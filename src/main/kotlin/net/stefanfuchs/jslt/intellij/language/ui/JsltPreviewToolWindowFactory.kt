package net.stefanfuchs.jslt.intellij.language.ui

import com.intellij.diff.DiffContentFactory
import com.intellij.diff.DiffManager
import com.intellij.diff.requests.SimpleDiffRequest
import com.intellij.icons.AllIcons
import com.intellij.json.JsonFileType
import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.editor.EditorFactory
import com.intellij.openapi.editor.event.DocumentEvent
import com.intellij.openapi.editor.event.DocumentListener
import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.fileEditor.FileEditorManagerEvent
import com.intellij.openapi.fileEditor.FileEditorManagerListener
import com.intellij.openapi.ide.CopyPasteManager
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.TextBrowseFolderListener
import com.intellij.openapi.ui.TextFieldWithBrowseButton
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.wm.ToolWindow
import com.intellij.openapi.wm.ToolWindowFactory
import com.intellij.ui.JBColor
import com.intellij.ui.LanguageTextField
import com.intellij.ui.components.JBCheckBox
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.components.JBTabbedPane
import com.intellij.ui.content.ContentFactory
import com.intellij.util.Alarm
import net.stefanfuchs.jslt.intellij.language.JsltFileType
import net.stefanfuchs.jslt.intellij.language.execution.JsltExecutionSettings
import net.stefanfuchs.jslt.intellij.language.execution.JsltRunner
import java.awt.BorderLayout
import java.awt.FlowLayout
import java.awt.datatransfer.StringSelection
import java.nio.charset.StandardCharsets
import javax.swing.JButton
import javax.swing.JPanel
import javax.swing.JSplitPane

/**
 * Dockable Tool Window providing a live split-view JSLT transformation preview,
 * external runtime variables editor, expected output diffing, and JUnit test export.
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
) : JPanel(BorderLayout(0, 6)), Disposable {

    private val settings = JsltExecutionSettings.getInstance(project)
    private val alarm = Alarm(Alarm.ThreadToUse.SWING_THREAD, this)

    private val jsonPathField = TextFieldWithBrowseButton()
    private val autoRunCheckBox = JBCheckBox("Auto-run", settings.autoRunPreview)
    private val experimentalCheckBox = JBCheckBox("Experimental", settings.enableExperimentalModule)
    private val runButton = JButton("Run", AllIcons.Actions.Execute)
    private val diffButton = JButton("Diff", AllIcons.Actions.Diff).apply {
        toolTipText = "Compare Actual Output with Expected Output tab"
    }
    private val copyTestButton = JButton("Copy JUnit", AllIcons.Actions.Copy).apply {
        toolTipText = "Copy JUnit 5 test case to clipboard"
    }
    private val statusLabel = JBLabel("Open a .jslt file to preview")

    private val jsonInputEditor = LanguageTextField(JsonFileType.INSTANCE.language, project, "{}", false)
    private val externalVarsEditor = LanguageTextField(JsonFileType.INSTANCE.language, project, "{}", false)
    private val expectedOutputEditor = LanguageTextField(JsonFileType.INSTANCE.language, project, "", false)
    private val jsonOutputEditor = LanguageTextField(JsonFileType.INSTANCE.language, project, "", false).apply {
        isViewer = true
    }

    private var currentJsltFile: VirtualFile? = null

    init {
        com.intellij.openapi.util.Disposer.register(parentDisposable, this)

        val jsonDescriptor = FileChooserDescriptorFactory.createSingleFileDescriptor(JsonFileType.INSTANCE)
            .withTitle("Select Sample JSON Input")
            .withDescription("Choose a JSON file to pair with the active JSLT file")
        jsonPathField.addBrowseFolderListener(object : TextBrowseFolderListener(jsonDescriptor, project) {
            override fun onFileChosen(chosenFile: VirtualFile) {
                super.onFileChosen(chosenFile)
                loadJsonFile(chosenFile)
                currentJsltFile?.let { jsltVf ->
                    settings.setPairedJsonPath(jsltVf.path, chosenFile.path)
                }
                scheduleRun()
            }
        })

        autoRunCheckBox.addActionListener {
            settings.autoRunPreview = autoRunCheckBox.isSelected
            if (autoRunCheckBox.isSelected) scheduleRun()
        }

        experimentalCheckBox.addActionListener {
            settings.enableExperimentalModule = experimentalCheckBox.isSelected
            scheduleRun()
        }

        runButton.addActionListener { runNow() }
        diffButton.addActionListener { showDiff() }
        copyTestButton.addActionListener { copyJUnitTest() }

        val topBar = JPanel(BorderLayout(6, 4))
        val controlsRow = JPanel(FlowLayout(FlowLayout.LEFT, 4, 2)).apply {
            add(runButton)
            add(autoRunCheckBox)
            add(experimentalCheckBox)
            add(diffButton)
            add(copyTestButton)
        }
        topBar.add(JBLabel("JSON: "), BorderLayout.WEST)
        topBar.add(jsonPathField, BorderLayout.CENTER)
        topBar.add(controlsRow, BorderLayout.EAST)

        val inputTabs = JBTabbedPane().apply {
            addTab("JSON Input", JBScrollPane(jsonInputEditor))
            addTab("External Vars", JBScrollPane(externalVarsEditor))
            addTab("Expected Output", JBScrollPane(expectedOutputEditor))
        }

        val outputPanel = JPanel(BorderLayout(0, 4)).apply {
            add(JBLabel("JSON Output:"), BorderLayout.NORTH)
            add(JBScrollPane(jsonOutputEditor), BorderLayout.CENTER)
        }

        val splitPane = JSplitPane(JSplitPane.VERTICAL_SPLIT, inputTabs, outputPanel).apply {
            resizeWeight = 0.48
        }

        add(topBar, BorderLayout.NORTH)
        add(splitPane, BorderLayout.CENTER)
        add(statusLabel, BorderLayout.SOUTH)

        // Listen for active editor changes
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

        // Listen for edits in open JSLT, JSON input, External Vars, or Expected Output
        EditorFactory.getInstance().eventMulticaster.addDocumentListener(
            object : DocumentListener {
                override fun documentChanged(event: DocumentEvent) {
                    val activeFile = currentJsltFile ?: return
                    if (event.document == externalVarsEditor.document) {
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

    fun onJsltFileSelected(jsltFile: VirtualFile) {
        currentJsltFile = jsltFile
        val pairedPath = settings.getPairedJsonPath(jsltFile.path)
        if (!pairedPath.isNullOrBlank()) {
            jsonPathField.text = pairedPath
            LocalFileSystem.getInstance().findFileByPath(pairedPath)?.let { loadJsonFile(it) }
        } else {
            jsonPathField.text = ""
        }
        externalVarsEditor.text = settings.getExternalVarsJson(jsltFile.path)
        expectedOutputEditor.text = settings.getExpectedJson(jsltFile.path)
        experimentalCheckBox.isSelected = settings.enableExperimentalModule
        if (settings.autoRunPreview) {
            scheduleRun()
        }
    }

    private fun loadJsonFile(vf: VirtualFile) {
        try {
            val content = String(vf.contentsToByteArray(), StandardCharsets.UTF_8)
            jsonInputEditor.text = content
        } catch (_: Exception) {
            // Keep existing inline text if file read fails
        }
    }

    private fun scheduleRun() {
        alarm.cancelAllRequests()
        alarm.addRequest({ runNow() }, 300)
    }

    fun runNow() {
        val jsltFile = currentJsltFile ?: return
        val jsltDoc = FileDocumentManager.getInstance().getDocument(jsltFile)
        val jsltText = jsltDoc?.text ?: String(jsltFile.contentsToByteArray(), StandardCharsets.UTF_8)
        val jsonText = jsonInputEditor.text
        val extVarsText = externalVarsEditor.text
        val enableExp = experimentalCheckBox.isSelected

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
                        jsonOutputEditor.text = result.formattedJson
                        statusLabel.foreground = JBColor.foreground()
                        statusLabel.text = "${jsltFile.name} — OK (${result.elapsedMs} ms)"
                    }
                    is JsltRunner.ExecutionResult.Failure -> {
                        statusLabel.foreground = JBColor.RED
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
        statusLabel.foreground = JBColor.foreground()
        statusLabel.text = "Copied JUnit test case to clipboard"
    }

    override fun dispose() {
        alarm.cancelAllRequests()
    }
}
