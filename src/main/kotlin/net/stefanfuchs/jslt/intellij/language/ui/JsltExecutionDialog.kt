package net.stefanfuchs.jslt.intellij.language.ui

import com.intellij.icons.AllIcons
import com.intellij.json.JsonFileType
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.editor.event.DocumentEvent
import com.intellij.openapi.editor.event.DocumentListener
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.ui.JBColor
import com.intellij.ui.LanguageTextField
import com.intellij.ui.OnePixelSplitter
import com.intellij.ui.components.JBLabel
import com.intellij.ui.dsl.builder.Align
import com.intellij.ui.dsl.builder.panel
import com.intellij.util.Alarm
import com.intellij.util.ui.JBDimension
import com.intellij.util.ui.JBUI
import net.stefanfuchs.jslt.intellij.language.JsltLanguage
import net.stefanfuchs.jslt.intellij.language.execution.JsltExecutionSettings
import net.stefanfuchs.jslt.intellij.language.execution.JsltRunner
import java.awt.BorderLayout
import java.awt.event.ActionEvent
import javax.swing.AbstractAction
import javax.swing.Action
import javax.swing.JComponent
import javax.swing.JPanel

/**
 * Modal JSLT transformation executor with line-numbered editors,
 * instant auto-execution on open/edit, and OnePixelSplitter layout.
 */
class JsltExecutionDialog(
    private val project: Project,
    jsltContent: String = "",
    jsonContent: String = "",
    private val jsltFile: VirtualFile? = null
) : DialogWrapper(project) {

    private val alarm = Alarm(Alarm.ThreadToUse.SWING_THREAD, disposable)

    private val jsltEditor = JsltEditorUiUtil.configureEditor(
        LanguageTextField(JsltLanguage, project, jsltContent, false)
    )
    private val jsonInputEditor = JsltEditorUiUtil.configureEditor(
        LanguageTextField(JsonFileType.INSTANCE.language, project, jsonContent, false)
    )
    private val jsonOutputEditor = JsltEditorUiUtil.configureEditor(
        LanguageTextField(JsonFileType.INSTANCE.language, project, "", false),
        viewer = true
    )
    private val statusLabel = JBLabel("Ready", AllIcons.General.Information, JBLabel.LEFT).apply {
        border = JBUI.Borders.empty(6, 4, 0, 4)
    }

    init {
        title = "JSLT Transformation Executor"
        setOKButtonText("Close")

        val listener = object : DocumentListener {
            override fun documentChanged(event: DocumentEvent) {
                alarm.cancelAllRequests()
                alarm.addRequest({ executeTransformation() }, 150)
            }
        }
        jsltEditor.document.addDocumentListener(listener, disposable)
        jsonInputEditor.document.addDocumentListener(listener, disposable)

        init()

        if (jsltContent.isNotBlank() && jsonContent.isNotBlank()) {
            executeTransformation()
        }
    }

    override fun createCenterPanel(): JComponent {
        val jsltPanel = labeledEditorPanel("JSLT Transformation", jsltEditor)
        val jsonInputPanel = labeledEditorPanel("JSON Input", jsonInputEditor)
        val outputPanel = labeledEditorPanel("JSON Output", jsonOutputEditor)

        val inputSplitter = OnePixelSplitter(true, "jslt.dialog.input.splitter", 0.5f).apply {
            firstComponent = jsltPanel
            secondComponent = jsonInputPanel
        }

        val mainSplitter = OnePixelSplitter(false, "jslt.dialog.main.splitter", 0.5f).apply {
            firstComponent = inputSplitter
            secondComponent = outputPanel
        }

        return panel {
            row {
                cell(mainSplitter)
                    .align(Align.FILL)
            }.resizableRow()
            row {
                cell(statusLabel)
                    .align(Align.FILL)
            }
        }.apply {
            preferredSize = JBDimension(980, 640)
        }
    }

    private fun labeledEditorPanel(title: String, editor: LanguageTextField): JPanel {
        val header = JBLabel(title).apply {
            border = JBUI.Borders.empty(0, 4, 4, 4)
            foreground = JBColor.namedColor("Label.infoForeground", JBColor.GRAY)
        }
        val borderedEditor = JPanel(BorderLayout()).apply {
            border = JBUI.Borders.customLine(JBColor.border())
            add(editor, BorderLayout.CENTER)
        }
        return JPanel(BorderLayout()).apply {
            add(header, BorderLayout.NORTH)
            add(borderedEditor, BorderLayout.CENTER)
        }
    }

    override fun createLeftSideActions(): Array<Action> {
        return arrayOf(object : AbstractAction("Execute", AllIcons.Actions.Execute) {
            override fun actionPerformed(e: ActionEvent?) = executeTransformation()
        })
    }

    override fun createActions(): Array<Action> = arrayOf(okAction)

    private fun executeTransformation() {
        val jsltText = jsltEditor.text
        val jsonText = jsonInputEditor.text
        if (jsltText.isBlank() || jsonText.isBlank()) return

        val settings = JsltExecutionSettings.getInstance(project)
        val extVars = jsltFile?.let { settings.getExternalVarsJson(it.path) } ?: "{}"

        ApplicationManager.getApplication().executeOnPooledThread {
            val result = JsltRunner.execute(
                jsltText = jsltText,
                jsonText = jsonText,
                jsltFile = jsltFile,
                externalVarsJson = extVars,
                enableExperimental = settings.enableExperimentalModule,
                project = project
            )
            ApplicationManager.getApplication().invokeLater {
                if (project.isDisposed) return@invokeLater
                when (result) {
                    is JsltRunner.ExecutionResult.Success -> {
                        jsonOutputEditor.text = result.formattedJson
                        statusLabel.icon = AllIcons.General.InspectionsOK
                        statusLabel.foreground = JBColor.namedColor("Label.foreground", JBColor.foreground())
                        statusLabel.text = "Transformation succeeded in ${result.elapsedMs} ms"
                    }
                    is JsltRunner.ExecutionResult.Failure -> {
                        statusLabel.icon = AllIcons.General.Error
                        statusLabel.foreground = JBColor.namedColor("Label.errorForeground", JBColor.RED)
                        statusLabel.text = "${result.errorType}: ${result.message}"
                        jsonOutputEditor.text = """
                            {
                              "error": "${result.errorType}",
                              "message": "${result.message.replace("\"", "\\\"")}"
                            }
                        """.trimIndent()
                    }
                }
            }
        }
    }
}
