package net.stefanfuchs.jslt.intellij.language.ui

import com.intellij.diff.DiffContentFactory
import com.intellij.diff.DiffManager
import com.intellij.diff.requests.SimpleDiffRequest
import com.intellij.icons.AllIcons
import com.intellij.json.JsonFileType
import com.intellij.openapi.Disposable
import com.intellij.openapi.actionSystem.*
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.editor.EditorFactory
import com.intellij.openapi.editor.event.DocumentEvent
import com.intellij.openapi.editor.event.DocumentListener
import com.intellij.openapi.fileChooser.FileChooser
import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.fileEditor.FileEditorManagerEvent
import com.intellij.openapi.fileEditor.FileEditorManagerListener
import com.intellij.openapi.ide.CopyPasteManager
import com.intellij.openapi.options.ShowSettingsUtil
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.SimpleToolWindowPanel
import com.intellij.openapi.ui.TextFieldWithBrowseButton
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.wm.ToolWindow
import com.intellij.openapi.wm.ToolWindowFactory
import com.intellij.ui.JBColor
import com.intellij.ui.LanguageTextField
import com.intellij.ui.OnePixelSplitter
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBTabbedPane
import com.intellij.ui.content.ContentFactory
import com.intellij.util.Alarm
import com.intellij.util.ui.JBUI
import net.stefanfuchs.jslt.intellij.language.JsltFileType
import net.stefanfuchs.jslt.intellij.language.ai.JsltAiPromptBuilder
import net.stefanfuchs.jslt.intellij.language.execution.JsltExecutionSettings
import net.stefanfuchs.jslt.intellij.language.execution.JsltRunner
import net.stefanfuchs.jslt.intellij.language.spi.JsltPreviewActionProvider
import net.stefanfuchs.jslt.intellij.language.spi.JsltPreviewContext
import java.awt.BorderLayout
import java.awt.Cursor
import java.awt.datatransfer.StringSelection
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.nio.charset.StandardCharsets
import javax.swing.JPanel

/**
 * Dockable Tool Window built with native IntelliJ New UI components:
 * SimpleToolWindowPanel, ActionToolbar, OnePixelSplitter, JBTabbedPane, and line-numbered editors.
 */
class JsltPreviewToolWindowFactory : ToolWindowFactory, DumbAware {

    override fun createToolWindowContent(project: Project, toolWindow: ToolWindow) {
        val panel = JsltPreviewPanel(project, toolWindow.disposable)
        val content = ContentFactory.getInstance().createContent(panel, "", false)
        toolWindow.contentManager.addContent(content)
    }
}

class JsltPreviewPanel(
    private val project: Project,
    parentDisposable: Disposable
) : SimpleToolWindowPanel(true, true), Disposable {

    private val settings = JsltExecutionSettings.getInstance(project)
    private val alarm = Alarm(Alarm.ThreadToUse.SWING_THREAD, this)

    private val jsonPathField = TextFieldWithBrowseButton()
    private val statusLabel = JBLabel("Open a .jslt file to preview", AllIcons.General.Information, JBLabel.LEFT).apply {
        border = JBUI.Borders.empty(4, 8)
    }
    private val timingLabel = JBLabel("").apply {
        border = JBUI.Borders.empty(4, 8)
        foreground = JBColor.namedColor("Label.infoForeground", JBColor.GRAY)
    }

    private val jsonInputEditor = JsltEditorUiUtil.configureEditor(
        LanguageTextField(JsonFileType.INSTANCE.language, project, "{}", false)
    )
    private val externalVarsEditor = JsltEditorUiUtil.configureEditor(
        LanguageTextField(JsonFileType.INSTANCE.language, project, "{}", false)
    )
    private val expectedOutputEditor = JsltEditorUiUtil.configureEditor(
        LanguageTextField(JsonFileType.INSTANCE.language, project, "", false)
    )
    private val jsonOutputEditor = JsltEditorUiUtil.configureEditor(
        LanguageTextField(JsonFileType.INSTANCE.language, project, "", false),
        viewer = true
    )

    private var currentJsltFile: VirtualFile? = null
    private var lastErrorMessage: String? = null

    init {
        Disposer.register(parentDisposable, this)

        val jsonDescriptor = FileChooserDescriptorFactory.createSingleFileDescriptor(JsonFileType.INSTANCE)
            .withTitle("Select Sample JSON Input")
            .withDescription("Choose a JSON file to pair with the active JSLT file")
        jsonPathField.addActionListener {
            FileChooser.chooseFile(jsonDescriptor, project, null) { chosenFile ->
                jsonPathField.text = chosenFile.presentableUrl
                loadJsonFile(chosenFile)
                currentJsltFile?.let { jsltVf ->
                    settings.setPairedJsonPath(jsltVf.path, chosenFile.path)
                }
                scheduleRun()
            }
        }

        toolbar = createToolbarPanel()

        val inputTabs = JBTabbedPane().apply {
            tabComponentInsets = JBUI.emptyInsets()
            addTab("JSON Input", jsonInputEditor)
            addTab("External Vars", externalVarsEditor)
            addTab("Expected Output", expectedOutputEditor)
        }

        val copyOutputIcon = JBLabel("Copy", AllIcons.Actions.Copy, JBLabel.RIGHT).apply {
            border = JBUI.Borders.empty(4, 8)
            foreground = JBColor.namedColor("Link.activeForeground", JBColor.BLUE)
            cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
            toolTipText = "Copy JSON output to clipboard"
            addMouseListener(object : MouseAdapter() {
                override fun mouseClicked(e: MouseEvent?) {
                    CopyPasteManager.getInstance().setContents(StringSelection(jsonOutputEditor.text))
                    statusLabel.icon = AllIcons.General.InspectionsOK
                    statusLabel.foreground = JBColor.namedColor("Label.foreground", JBColor.foreground())
                    statusLabel.text = "Copied JSON output to clipboard"
                }
            })
        }

        val outputHeader = JPanel(BorderLayout()).apply {
            border = JBUI.Borders.customLineBottom(JBColor.border())
            add(JBLabel("Output JSON").apply {
                border = JBUI.Borders.empty(5, 8)
                foreground = JBColor.namedColor("Label.infoForeground", JBColor.GRAY)
            }, BorderLayout.WEST)
            add(JPanel(BorderLayout()).apply {
                isOpaque = false
                add(timingLabel, BorderLayout.WEST)
                add(copyOutputIcon, BorderLayout.EAST)
            }, BorderLayout.EAST)
        }

        val outputPanel = JPanel(BorderLayout()).apply {
            add(outputHeader, BorderLayout.NORTH)
            add(jsonOutputEditor, BorderLayout.CENTER)
        }

        val splitter = OnePixelSplitter(true, "jslt.preview.splitter", 0.48f).apply {
            firstComponent = inputTabs
            secondComponent = outputPanel
        }

        val statusBar = JPanel(BorderLayout()).apply {
            border = JBUI.Borders.customLineTop(JBColor.border())
            add(statusLabel, BorderLayout.CENTER)
        }

        val centerPanel = JPanel(BorderLayout()).apply {
            add(splitter, BorderLayout.CENTER)
            add(statusBar, BorderLayout.SOUTH)
        }
        setContent(centerPanel)

        project.messageBus.connect(this).subscribe(
            FileEditorManagerListener.FILE_EDITOR_MANAGER,
            object : FileEditorManagerListener {
                override fun selectionChanged(event: FileEditorManagerEvent) {
                    val file = event.newFile
                    if (file != null && file.fileType == JsltFileType.INSTANCE) {
                        onJsltFileSelected(file)
                    }
                }
            }
        )

        EditorFactory.getInstance().eventMulticaster.addDocumentListener(
            object : DocumentListener {
                override fun documentChanged(event: DocumentEvent) {
                    val activeFile = currentJsltFile ?: return
                    if (event.document == jsonInputEditor.document) {
                        settings.setInlineInputJson(activeFile.path, jsonInputEditor.text)
                    } else if (event.document == externalVarsEditor.document) {
                        settings.setExternalVarsJson(activeFile.path, externalVarsEditor.text)
                    } else if (event.document == expectedOutputEditor.document) {
                        settings.setExpectedJson(activeFile.path, expectedOutputEditor.text)
                        return
                    }
                    if (!settings.autoRunPreview) return
                    val docFile = FileDocumentManager.getInstance().getFile(event.document)
                    if (docFile == activeFile ||
                        event.document == jsonInputEditor.document ||
                        event.document == externalVarsEditor.document
                    ) {
                        scheduleRun()
                    }
                }
            },
            this
        )

        FileEditorManager.getInstance(project).selectedFiles
            .firstOrNull { it.fileType == JsltFileType.INSTANCE }
            ?.let { onJsltFileSelected(it) }
    }

    private fun createToolbarPanel(): JPanel {
        val actionGroup = DefaultActionGroup().apply {
            add(object : AnAction("Run Transformation", "Execute JSLT now", AllIcons.Actions.Execute), DumbAware {
                override fun getActionUpdateThread() = ActionUpdateThread.BGT
                override fun actionPerformed(e: AnActionEvent) = runNow()
            })
            add(object : ToggleAction("Auto-Run", "Automatically run on edit", AllIcons.Actions.Restart), DumbAware {
                override fun getActionUpdateThread() = ActionUpdateThread.BGT
                override fun isSelected(e: AnActionEvent) = settings.autoRunPreview
                override fun setSelected(e: AnActionEvent, state: Boolean) {
                    settings.autoRunPreview = state
                    if (state) scheduleRun()
                }
            })
            add(object : ToggleAction("Experimental (group-by)", "Enable JSLT ExperimentalModule", AllIcons.Actions.Lightning), DumbAware {
                override fun getActionUpdateThread() = ActionUpdateThread.BGT
                override fun isSelected(e: AnActionEvent) = settings.enableExperimentalModule
                override fun setSelected(e: AnActionEvent, state: Boolean) {
                    settings.enableExperimentalModule = state
                    scheduleRun()
                }
            })
            addSeparator()
            add(object : AnAction("Diff with Expected", "Compare actual output with Expected Output tab", AllIcons.Actions.Diff), DumbAware {
                override fun getActionUpdateThread() = ActionUpdateThread.BGT
                override fun actionPerformed(e: AnActionEvent) = showDiff()
            })
            add(object : AnAction("Copy JUnit 5 Test", "Copy a JUnit 5 test case to clipboard", AllIcons.Actions.Copy), DumbAware {
                override fun getActionUpdateThread() = ActionUpdateThread.BGT
                override fun actionPerformed(e: AnActionEvent) = copyJUnitTest()
            })
            add(object : AnAction("Copy AI Prompt", "Copy a structured JSLT prompt for AI assistants", AllIcons.Actions.IntentionBulb), DumbAware {
                override fun getActionUpdateThread() = ActionUpdateThread.BGT
                override fun actionPerformed(e: AnActionEvent) = copyAiPrompt()
            })
            val extraActions = JsltPreviewActionProvider.EP_NAME.extensionList
                .flatMap { it.createActions(createPreviewContext()) }
            if (extraActions.isNotEmpty()) {
                addSeparator()
                extraActions.forEach { add(it) }
            }
            addSeparator()
            add(object : AnAction("JSLT Settings", "Configure external variables and custom functions", AllIcons.General.Settings), DumbAware {
                override fun getActionUpdateThread() = ActionUpdateThread.BGT
                override fun actionPerformed(e: AnActionEvent) {
                    ShowSettingsUtil.getInstance().showSettingsDialog(project, JsltConfigurable::class.java)
                }
            })
        }

        val actionToolbar = ActionManager.getInstance().createActionToolbar("JsltPreviewToolbar", actionGroup, true)
        actionToolbar.targetComponent = this

        val filePickerPanel = JPanel(BorderLayout(JBUI.scale(6), 0)).apply {
            border = JBUI.Borders.empty(2, 8, 4, 8)
            add(JBLabel("Input JSON:"), BorderLayout.WEST)
            add(jsonPathField, BorderLayout.CENTER)
        }

        return JPanel(BorderLayout()).apply {
            border = JBUI.Borders.customLineBottom(JBColor.border())
            add(actionToolbar.component, BorderLayout.NORTH)
            add(filePickerPanel, BorderLayout.SOUTH)
        }
    }

    fun onJsltFileSelected(jsltFile: VirtualFile) {
        currentJsltFile = jsltFile
        val pairedPath = settings.getPairedJsonPath(jsltFile.path)
        if (!pairedPath.isNullOrBlank()) {
            jsonPathField.text = pairedPath
            val vf = JsltRunner.findVirtualFile(pairedPath)
            vf?.let { loadJsonFile(it) }
        } else {
            jsonPathField.text = ""
            val inlineJson = settings.getInlineInputJson(jsltFile.path)
            if (inlineJson.isNotBlank()) {
                jsonInputEditor.text = inlineJson
            }
        }
        externalVarsEditor.text = settings.getExternalVarsJson(jsltFile.path)
        expectedOutputEditor.text = settings.getExpectedJson(jsltFile.path)
        if (settings.autoRunPreview) {
            scheduleRun()
        }
    }

    private fun loadJsonFile(vf: VirtualFile) {
        try {
            val cached = FileDocumentManager.getInstance().getCachedDocument(vf)
            jsonInputEditor.text = cached?.text ?: String(vf.contentsToByteArray(), StandardCharsets.UTF_8)
        } catch (_: Exception) {
            // Keep existing inline text if file read fails
        }
    }

    private fun scheduleRun() {
        alarm.cancelAllRequests()
        alarm.addRequest({ runNow() }, 150)
    }

    fun runNow() {
        val jsltFile = currentJsltFile ?: return
        val jsltDoc = FileDocumentManager.getInstance().getDocument(jsltFile)
        val jsltText = jsltDoc?.text ?: String(jsltFile.contentsToByteArray(), StandardCharsets.UTF_8)
        val jsonText = jsonInputEditor.text
        val extVarsText = externalVarsEditor.text
        val enableExp = settings.enableExperimentalModule

        ApplicationManager.getApplication().executeOnPooledThread {
            val result = JsltRunner.execute(
                jsltText = jsltText,
                jsonText = jsonText,
                jsltFile = jsltFile,
                externalVarsJson = extVarsText,
                enableExperimental = enableExp,
                project = project
            )
            ApplicationManager.getApplication().invokeLater {
                if (project.isDisposed) return@invokeLater
                when (result) {
                    is JsltRunner.ExecutionResult.Success -> {
                        lastErrorMessage = null
                        jsonOutputEditor.text = result.formattedJson
                        timingLabel.text = "${result.elapsedMs} ms"
                        statusLabel.icon = AllIcons.General.InspectionsOK
                        statusLabel.foreground = JBColor.namedColor("Label.foreground", JBColor.foreground())
                        statusLabel.text = "${jsltFile.name} — OK"
                    }
                    is JsltRunner.ExecutionResult.Failure -> {
                        lastErrorMessage = "${result.errorType}: ${result.message}"
                        timingLabel.text = ""
                        statusLabel.icon = AllIcons.General.Error
                        statusLabel.foreground = JBColor.namedColor("Label.errorForeground", JBColor.RED)
                        statusLabel.text = "${result.errorType}: ${result.message}"
                    }
                }
            }
        }
    }

    private fun showDiff() {
        val contentFactory = DiffContentFactory.getInstance()
        val expectedContent = contentFactory.create(project, expectedOutputEditor.text, JsonFileType.INSTANCE)
        val actualContent = contentFactory.create(project, jsonOutputEditor.text, JsonFileType.INSTANCE)
        val request = SimpleDiffRequest(
            "JSLT Output Diff (${currentJsltFile?.name ?: "Preview"})",
            expectedContent,
            actualContent,
            "Expected Output",
            "Actual Output"
        )
        DiffManager.getInstance().showDiff(project, request)
    }

    private fun copyJUnitTest() {
        val jsltFile = currentJsltFile
        val jsltText = if (jsltFile != null) {
            FileDocumentManager.getInstance().getDocument(jsltFile)?.text
                ?: String(jsltFile.contentsToByteArray(), StandardCharsets.UTF_8)
        } else ""
        val inputJson = jsonInputEditor.text
        val expectedJson = expectedOutputEditor.text.ifBlank { jsonOutputEditor.text }

        val snippet = """
            @Test
            void testJsltTransformation() {
                String jslt = ${"\"\"\""}
            $jsltText
                ${"\"\"\""};
                String inputJson = ${"\"\"\""}
            $inputJson
                ${"\"\"\""};
                String expectedJson = ${"\"\"\""}
            $expectedJson
                ${"\"\"\""};

                var mapper = tools.jackson.databind.json.JsonMapper.builder().build();
                var expr = com.schibsted.spt.data.jslt.Parser.compileString(jslt);
                var actual = expr.apply(mapper.readTree(inputJson));
                assertEquals(mapper.readTree(expectedJson), actual);
            }
        """.trimIndent()

        CopyPasteManager.getInstance().setContents(StringSelection(snippet))
        statusLabel.icon = AllIcons.General.InspectionsOK
        statusLabel.foreground = JBColor.namedColor("Label.foreground", JBColor.foreground())
        statusLabel.text = "Copied JUnit test case to clipboard"
    }

    private fun copyAiPrompt() {
        val jsltFile = currentJsltFile
        val jsltText = if (jsltFile != null) {
            FileDocumentManager.getInstance().getDocument(jsltFile)?.text
                ?: String(jsltFile.contentsToByteArray(), StandardCharsets.UTF_8)
        } else ""

        val prompt = JsltAiPromptBuilder.buildPrompt(
            jsltText = jsltText,
            inputJson = jsonInputEditor.text,
            externalVarsJson = externalVarsEditor.text,
            expectedOutputJson = expectedOutputEditor.text,
            lastError = lastErrorMessage
        )

        CopyPasteManager.getInstance().setContents(StringSelection(prompt))
        statusLabel.icon = AllIcons.General.InspectionsOK
        statusLabel.foreground = JBColor.namedColor("Label.foreground", JBColor.foreground())
        statusLabel.text = "Copied AI prompt to clipboard"
    }

    private fun createPreviewContext(): JsltPreviewContext = object : JsltPreviewContext {
        override val project: Project get() = this@JsltPreviewPanel.project
        override fun getCurrentJsltFile(): VirtualFile? = currentJsltFile
        override fun getInputJson(): String = jsonInputEditor.text
        override fun getExternalVarsJson(): String = externalVarsEditor.text
        override fun setExternalVarsJson(json: String) {
            externalVarsEditor.text = json
            currentJsltFile?.let { settings.setExternalVarsJson(it.path, json) }
        }
        override fun getExpectedJson(): String = expectedOutputEditor.text
        override fun isExperimentalEnabled(): Boolean = settings.enableExperimentalModule
        override fun setStatus(icon: javax.swing.Icon, message: String, isError: Boolean) {
            statusLabel.icon = icon
            statusLabel.foreground = if (isError) {
                JBColor.namedColor("Label.errorForeground", JBColor.RED)
            } else {
                JBColor.namedColor("Label.foreground", JBColor.foreground())
            }
            statusLabel.text = message
        }
        override fun scheduleRun() = this@JsltPreviewPanel.scheduleRun()
    }

    override fun dispose() {
        alarm.cancelAllRequests()
    }
}
