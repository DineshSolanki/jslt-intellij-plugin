package net.stefanfuchs.jslt.intellij.language

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import net.stefanfuchs.jslt.intellij.language.execution.JsltExecutionSettings

class JsltAnnotatorAndQuickFixTest : BasePlatformTestCase() {

    fun testValidJsltHasNoErrorsOrWarnings() {
        myFixture.configureByText(
            "valid.jslt",
            """
            let greeting = "Hello"
            def greet(name)
              ${'$'}greeting + ", " + ${'$'}name

            {
              "message": greet(.user.name),
              "count": size(.items)
            }
            """.trimIndent()
        )
        myFixture.checkHighlighting(false, false, true)
    }

    fun testUnusedVariableWarningAndQuickFix() {
        myFixture.configureByText(
            "unused.jslt",
            """
            let <warning descr="Unused variable 'unused'"><caret>unused</warning> = 42
            {"ok": true}
            """.trimIndent()
        )
        myFixture.checkHighlighting(true, false, false)

        val fix = myFixture.findSingleIntention("Remove unused variable 'unused'")
        myFixture.launchAction(fix)
        myFixture.checkResult("""{"ok": true}""".trimIndent())
    }

    fun testBuiltinArityError() {
        myFixture.configureByText(
            "arity.jslt",
            """
            {"len": <error descr="Function 'size' expects 1 parameter(s), but 2 provided">size(.a, .b)</error>}
            """.trimIndent()
        )
        myFixture.checkHighlighting(true, false, false)
    }

    fun testCircularImportError() {
        myFixture.addFileToProject("b.jslt", """import "a.jslt" as a""")
        myFixture.configureByText(
            "a.jslt",
            """import "<error descr="Circular import detected">b.jslt</error>" as <warning descr="Unused import alias 'b'">b</warning>"""
        )
        myFixture.checkHighlighting(true, false, false)
    }

    fun testKnownExternalVariableHasNoWarning() {
        myFixture.configureByText(
            "camel.jslt",
            """{"tenant": ${'$'}headers.tenant}"""
        )
        myFixture.checkHighlighting(true, false, false)
    }

    fun testRedundantIfElseSimplificationQuickFix() {
        myFixture.configureByText(
            "simplify_if.jslt",
            """{"ok": <weak_warning descr="Redundant if-else can be simplified to 'boolean(.flag)'"><caret>if (.flag) true else false</weak_warning>}"""
        )
        myFixture.checkHighlighting(true, false, true)
        val fix = myFixture.findSingleIntention("Simplify to 'boolean(.flag)'")
        myFixture.launchAction(fix)
        myFixture.checkResult("""{"ok": boolean(.flag)}""")
    }

    fun testRedundantSizeZeroSimplificationQuickFix() {
        myFixture.configureByText(
            "simplify_size.jslt",
            """{"empty": <weak_warning descr="Redundant size check can be simplified to 'not(.items)'"><caret>size(.items) == 0</weak_warning>}"""
        )
        myFixture.checkHighlighting(true, false, true)
        val fix = myFixture.findSingleIntention("Simplify to 'not(.items)'")
        myFixture.launchAction(fix)
        myFixture.checkResult("""{"empty": not(.items)}""")
    }

    fun testVariableShadowingWarning() {
        myFixture.configureByText(
            "shadow.jslt",
            """
            let x = 1
            def f()
              let <weak_warning descr="Variable 'x' shadows an outer declaration">x</weak_warning> = 2
              ${'$'}x

            {"a": ${'$'}x, "b": f()}
            """.trimIndent()
        )
        myFixture.checkHighlighting(true, false, true)
    }

    fun testCreateLetAndDefQuickFixes() {
        myFixture.configureByText(
            "create_fixes.jslt",
            """{"v": <warning descr="Unknown variable"><caret>${'$'}missingVar</warning>}"""
        )
        myFixture.checkHighlighting(true, false, false)
        val fix = myFixture.findSingleIntention("Create 'let missingVar' declaration")
        myFixture.launchAction(fix)
        assertTrue(myFixture.file.text.contains("let missingVar = null"))

        myFixture.configureByText(
            "create_func.jslt",
            """{"v": <warning descr="Undefined function"><caret>missingFunc</warning>(.a, .b)}"""
        )
        myFixture.checkHighlighting(true, false, false)
        val funcFix = myFixture.findSingleIntention("Create function 'def missingFunc(...)'")
        myFixture.launchAction(funcFix)
        assertTrue(myFixture.file.text.contains("def missingFunc(arg1, arg2)"))
    }

    fun testCustomFunctionFromSettingsHasNoWarning() {
        val settings = JsltExecutionSettings.getInstance(project)
        settings.customFunctions = mutableListOf("my-java-fn")
        try {
            myFixture.configureByText(
                "custom_fn.jslt",
                """{"v": my-java-fn(.a)}"""
            )
            myFixture.checkHighlighting(true, false, false)
        } finally {
            settings.customFunctions = mutableListOf()
        }
    }

    fun testLeftBiasedObjectMergeWarning() {
        myFixture.configureByText(
            "merge_warn.jslt",
            """{"a": 1} <weak_warning descr="JSLT object '+' is left-biased: left key(s) 'a' take precedence over right">+</weak_warning> {"a": 2}"""
        )
        myFixture.checkHighlighting(true, false, true)
    }

    fun testGotchaDocsContainWarnings() {
        val formatTimeDoc = JsltBuiltinFunctions.getSpec("format-time")?.description ?: ""
        assertTrue(formatTimeDoc.contains("SECONDS"))
        val fallbackDoc = JsltBuiltinFunctions.getSpec("fallback")?.description ?: ""
        assertTrue(fallbackDoc.contains("0 and false"))
    }
}
