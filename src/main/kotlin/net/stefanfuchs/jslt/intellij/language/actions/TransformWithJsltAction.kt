package net.stefanfuchs.jslt.intellij.language.actions

import com.intellij.icons.AllIcons
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.application.WriteAction
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.ui.popup.JBPopupFactory
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.wm.ToolWindowManager
import com.intellij.psi.search.FileTypeIndex
import com.intellij.psi.search.GlobalSearchScope
import net.stefanfuchs.jslt.intellij.language.JsltFileType
import net.stefanfuchs.jslt.intellij.language.execution.JsltExecutionSettings
import java.awt.Component
import java.nio.charset.StandardCharsets
import javax.swing.DefaultListCellRenderer
import javax.swing.JList

/**
 * JSON-first workflow action: from any `.json` file, pick an existing `.jslt` or create a new one,
 * pair the JSON file as its input, open the `.jslt` in the editor, and show JSLT Preview.
 */
class TransformWithJsltAction : AnAction(), DumbAware {

    sealed class Choice {
        object CreateNew : Choice()
        data class Existing(val file: VirtualFile) : Choice()
    }

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

    override fun update(e: AnActionEvent) {
        val vf = e.getData(CommonDataKeys.VIRTUAL_FILE)
        val isJson = vf != null && !vf.isDirectory && vf.extension.equals("json", ignoreCase = true)
        e.presentation.isEnabledAndVisible = isJson
    }

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        val jsonFile = e.getData(CommonDataKeys.VIRTUAL_FILE) ?: return

        val jsltFiles = FileTypeIndex.getFiles(JsltFileType.INSTANCE, GlobalSearchScope.projectScope(project))
            .sortedBy { it.name.lowercase() }

        val choices = buildList {
            add(Choice.CreateNew)
            jsltFiles.forEach { add(Choice.Existing(it)) }
        }

        JBPopupFactory.getInstance()
            .createPopupChooserBuilder(choices)
            .setTitle("Transform ${jsonFile.name} with JSLT")
            .setRenderer(object : DefaultListCellRenderer() {
                override fun getListCellRendererComponent(
                    list: JList<*>?,
                    value: Any?,
                    index: Int,
                    isSelected: Boolean,
                    cellHasFocus: Boolean
                ): Component {
                    super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus)
                    when (value) {
                        is Choice.CreateNew -> {
                            icon = AllIcons.General.Add
                            text = "Create New JSLT File..."
                        }
                        is Choice.Existing -> {
                            icon = JsltFileType.INSTANCE.icon
                            text = "${value.file.name}  (${value.file.parent?.name ?: ""})"
                        }
                    }
                    return this
                }
            })
            .setItemChosenCallback { choice ->
                when (choice) {
                    is Choice.CreateNew -> promptAndCreateJslt(project, jsonFile)
                    is Choice.Existing -> pairAndOpenPreview(project, choice.file, jsonFile)
                }
            }
            .createPopup()
            .showInBestPositionFor(e.dataContext)
    }

    private fun promptAndCreateJslt(project: Project, jsonFile: VirtualFile) {
        val defaultName = "${jsonFile.nameWithoutExtension}.jslt"
        val entered = Messages.showInputDialog(
            project,
            "Enter file name for the new JSLT transformation:",
            "Create New JSLT File",
            Messages.getQuestionIcon(),
            defaultName,
            null
        )?.trim().orEmpty()
        if (entered.isEmpty()) return

        val fileName = if (entered.endsWith(".jslt", ignoreCase = true)) entered else "$entered.jslt"
        val parentDir = jsonFile.parent ?: return
        val created = createOrGetJsltFile(parentDir, fileName) ?: return
        pairAndOpenPreview(project, created, jsonFile)
    }

    companion object {
        fun createOrGetJsltFile(parentDir: VirtualFile, fileName: String): VirtualFile? {
            parentDir.findChild(fileName)?.let { return it }
            return WriteAction.compute<VirtualFile?, Throwable> {
                val vf = parentDir.createChildData(this, fileName)
                val starter = """
                    // Transform paired JSON input
                    {
                      "result": .
                    }
                """.trimIndent() + "\n"
                vf.setBinaryContent(starter.toByteArray(StandardCharsets.UTF_8))
                vf
            }
        }

        fun pairAndOpenPreview(project: Project, jsltFile: VirtualFile, jsonFile: VirtualFile) {
            JsltExecutionSettings.getInstance(project).setPairedJsonPath(jsltFile.path, jsonFile.path)
            FileEditorManager.getInstance(project).openFile(jsltFile, true)
            ToolWindowManager.getInstance(project).getToolWindow("JSLT Preview")?.show()
        }
    }
}
