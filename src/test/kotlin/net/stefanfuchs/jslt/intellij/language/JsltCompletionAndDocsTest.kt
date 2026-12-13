package net.stefanfuchs.jslt.intellij.language

import com.intellij.codeInsight.documentation.DocumentationManager
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import net.stefanfuchs.jslt.intellij.language.execution.JsltExecutionSettings

class JsltCompletionAndDocsTest : BasePlatformTestCase() {

    fun testBuiltinFunctionCompletionInsertsParentheses() {
        myFixture.configureByText("comp.jslt", """{"v": lowerc<caret>}""")
        myFixture.completeBasic()
        myFixture.checkResult("""{"v": lowercase(<caret>)}""")
    }

    fun testImportedFunctionCompletion() {
        myFixture.addFileToProject(
            "utils.jslt",
            """
            def format-id(id)
              "ID-" + string(${'$'}id)
            """.trimIndent()
        )
        myFixture.configureByText(
            "main.jslt",
            """
            import "utils.jslt" as u
            {"id": u:form<caret>}
            """.trimIndent()
        )
        myFixture.completeBasic()
        myFixture.checkResult(
            """
            import "utils.jslt" as u
            {"id": u:format-id(<caret>)}
            """.trimIndent()
        )
    }

    fun testDocumentationProviderForUserFunction() {
        myFixture.configureByText(
            "docs.jslt",
            """
            // Formats a user display name.
            def format-user(name)
              trim(${'$'}name)

            {"name": form<caret>at-user(.name)}
            """.trimIndent()
        )
        val elementAtCaret = myFixture.file.findElementAt(myFixture.caretOffset)
        val originalElement = elementAtCaret
        val targetElement = DocumentationManager.getInstance(project)
            .findTargetElement(myFixture.editor, myFixture.file, elementAtCaret)
        val doc = JsltDocumentationProvider().generateDoc(targetElement, originalElement)
        assertNotNull(doc)
        assertTrue(doc!!.contains("Formats a user display name."))
        assertTrue(doc.contains("def format-user(name)"))
    }

    fun testRenameVariable() {
        myFixture.configureByText(
            "rename.jslt",
            """
            let oldName = "x"
            {"val": ${'$'}old<caret>Name}
            """.trimIndent()
        )
        myFixture.renameElementAtCaret("newName")
        myFixture.checkResult(
            """
            let newName = "x"
            {"val": ${'$'}newName}
            """.trimIndent()
        )
    }

    fun testJsonPathCompletionFromPairedFile() {
        val jsonFile = myFixture.addFileToProject(
            "payload.json",
            """{"customer": {"firstName": "Ada", "email": "ada@example.com"}}"""
        )
        val jsltFile = myFixture.configureByText(
            "path_comp.jslt",
            """{"name": .customer.first<caret>}"""
        )
        val settings = JsltExecutionSettings.getInstance(project)
        settings.setPairedJsonPath(jsltFile.virtualFile.path, jsonFile.virtualFile.path)
        try {
            myFixture.completeBasic()
            myFixture.checkResult("""{"name": .customer.firstName<caret>}""")
        } finally {
            settings.setPairedJsonPath(jsltFile.virtualFile.path, null)
        }
    }

    fun testBuiltinFunctionDocumentation() {
        myFixture.configureByText(
            "builtin_doc.jslt",
            """{"v": form<caret>at-time(now(), "yyyy")}"""
        )
        val elementAtCaret = myFixture.file.findElementAt(myFixture.caretOffset)
        val doc = JsltDocumentationProvider().generateDoc(elementAtCaret, elementAtCaret)
        assertNotNull(doc)
        assertTrue(doc!!.contains("format-time"))
        assertTrue(doc.contains("Time (built-in)"))
    }

    fun testCustomFunctionCompletion() {
        val settings = JsltExecutionSettings.getInstance(project)
        settings.customFunctions = mutableListOf("enrich-event")
        try {
            myFixture.configureByText("custom_comp.jslt", """{"e": enri<caret>}""")
            myFixture.completeBasic()
            myFixture.checkResult("""{"e": enrich-event(<caret>)}""")
        } finally {
            settings.customFunctions = mutableListOf()
        }
    }
}
