package net.stefanfuchs.jslt.intellij.language.actions

import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.testFramework.TestActionEvent
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import net.stefanfuchs.jslt.intellij.language.execution.JsltExecutionSettings

class TransformWithJsltActionTest : BasePlatformTestCase() {

    fun testActionVisibleOnlyForJsonFiles() {
        val jsonFile = myFixture.configureByText("payload.json", """{"id": 1}""").virtualFile
        val jsltFile = myFixture.configureByText("transform.jslt", """{"id": .id}""").virtualFile

        val action = TransformWithJsltAction()

        val jsonEvent = TestActionEvent.createTestEvent(action) { dataId ->
            when (dataId) {
                CommonDataKeys.VIRTUAL_FILE.name -> jsonFile
                CommonDataKeys.PROJECT.name -> project
                else -> null
            }
        }
        action.update(jsonEvent)
        assertTrue(jsonEvent.presentation.isEnabledAndVisible)

        val jsltEvent = TestActionEvent.createTestEvent(action) { dataId ->
            when (dataId) {
                CommonDataKeys.VIRTUAL_FILE.name -> jsltFile
                CommonDataKeys.PROJECT.name -> project
                else -> null
            }
        }
        action.update(jsltEvent)
        assertFalse(jsltEvent.presentation.isEnabledAndVisible)
    }

    fun testCreateAndPairJsltWithJson() {
        val jsonFile = myFixture.configureByText("order.json", """{"orderId": 42}""").virtualFile
        val created = TransformWithJsltAction.createOrGetJsltFile(jsonFile.parent, "order.jslt")
        assertNotNull(created)

        TransformWithJsltAction.pairAndOpenPreview(project, created!!, jsonFile)
        val paired = JsltExecutionSettings.getInstance(project).getPairedJsonPath(created.path)
        assertEquals(jsonFile.path, paired)
    }
}
