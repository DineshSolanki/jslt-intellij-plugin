package net.stefanfuchs.jslt.intellij.language

import com.intellij.testFramework.fixtures.BasePlatformTestCase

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
}
