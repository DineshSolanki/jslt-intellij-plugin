package net.stefanfuchs.jslt.intellij.language

import com.intellij.application.options.SmartIndentOptionsEditor
import com.intellij.execution.configurations.RuntimeConfigurationError
import com.intellij.lang.injection.InjectedLanguageManager
import com.intellij.psi.PsiLiteralExpression
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import net.stefanfuchs.jslt.intellij.language.execution.JsltConfigurationType
import net.stefanfuchs.jslt.intellij.language.execution.JsltRunConfiguration

class JsltFeaturesIntegrationTest : BasePlatformTestCase() {

    fun testJavaStringInjection() {
        myFixture.configureByText(
            "Sample.java",
            """
            class Sample {
                String jslt = "// JSLT\n{\"hello\": uppercase(.name)}";
            }
            """.trimIndent()
        )
        myFixture.doHighlighting()
        val literal = PsiTreeUtil.findChildOfType(myFixture.file, PsiLiteralExpression::class.java)
        assertNotNull(literal)
        val injectedFiles = InjectedLanguageManager.getInstance(project).getInjectedPsiFiles(literal!!)
        assertNotNull("Expected injected JSLT PSI file", injectedFiles)
        assertTrue(injectedFiles!!.any { it.first.language == JsltLanguage })
    }

    fun testYamlMultilineInjection() {
        myFixture.configureByText(
            "transform.yaml",
            """
            transform: >
              // JSLT
              {"hello": <caret>lowercase(.name)}
            """.trimIndent()
        )
        // YAML plugin may not be enabled in minimal test sandboxes if intellij.json.split is absent
        if (myFixture.file.language.id.equals("yaml", ignoreCase = true)) {
            myFixture.doHighlighting()
            val injectedFile = InjectedLanguageManager.getInstance(project)
                .findInjectedElementAt(myFixture.file, myFixture.caretOffset)
                ?.containingFile
            assertNotNull("Expected JSLT to be injected into YAML scalar", injectedFile)
            assertEquals(JsltLanguage, injectedFile!!.language)
        }
    }

    fun testCodeStyleIndentOptionsEditor() {
        val provider = JsltLanguageCodeStyleSettingsProvider()
        val editor = provider.getIndentOptionsEditor()
        assertNotNull(editor)
        assertTrue(editor is SmartIndentOptionsEditor)
    }

    fun testRunConfigurationValidation() {
        val type = JsltConfigurationType()
        val factory = type.configurationFactories.first()
        val config = JsltRunConfiguration(project, factory, "TestJslt")

        try {
            config.checkConfiguration()
            fail("Expected RuntimeConfigurationError for empty JSLT path")
        } catch (_: RuntimeConfigurationError) {
            // expected
        }

        config.jsltFilePath = "/a.jslt"
        config.jsonFilePath = "/b.json"
        config.checkConfiguration()
    }
}
