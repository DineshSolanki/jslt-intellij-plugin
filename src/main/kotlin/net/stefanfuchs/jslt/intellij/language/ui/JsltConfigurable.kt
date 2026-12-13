package net.stefanfuchs.jslt.intellij.language.ui

import com.intellij.openapi.options.Configurable
import com.intellij.openapi.project.Project
import com.intellij.ui.components.JBCheckBox
import com.intellij.ui.components.JBTextField
import com.intellij.util.ui.FormBuilder
import net.stefanfuchs.jslt.intellij.language.execution.JsltExecutionSettings
import java.awt.BorderLayout
import javax.swing.JButton
import javax.swing.JComponent
import javax.swing.JPanel

/**
 * Project-level Settings page (Settings -> Tools -> JSLT Language Support)
 * for configuring known external variables, custom Java functions, and experimental features.
 */
class JsltConfigurable(private val project: Project) : Configurable {

    private val settings = JsltExecutionSettings.getInstance(project)
    private val externalVarsField = JBTextField()
    private val customFunctionsField = JBTextField()
    private val experimentalCheckBox = JBCheckBox("Enable ExperimentalModule (e.g. group-by)")

    override fun getDisplayName(): String = "JSLT Language Support"

    override fun createComponent(): JComponent {
        val camelPresetBtn = JButton("Apache Camel Preset").apply {
            addActionListener {
                val current = parseCsv(externalVarsField.text).toMutableSet()
                current.addAll(JsltExecutionSettings.CAMEL_PRESET_VARIABLES)
                externalVarsField.text = current.joinToString(", ")
            }
        }

        val externalVarsRow = JPanel(BorderLayout(6, 0)).apply {
            add(externalVarsField, BorderLayout.CENTER)
            add(camelPresetBtn, BorderLayout.EAST)
        }

        reset()

        return FormBuilder.createFormBuilder()
            .addLabeledComponent("Known external variables (comma-separated):", externalVarsRow)
            .addLabeledComponent("Custom Java functions (comma-separated):", customFunctionsField)
            .addComponent(experimentalCheckBox)
            .addComponentFillVertically(JPanel(), 0)
            .panel
    }

    override fun isModified(): Boolean {
        return parseCsv(externalVarsField.text) != settings.knownExternalVariables ||
            parseCsv(customFunctionsField.text) != settings.customFunctions ||
            experimentalCheckBox.isSelected != settings.enableExperimentalModule
    }

    override fun apply() {
        settings.knownExternalVariables = parseCsv(externalVarsField.text).toMutableList()
        settings.customFunctions = parseCsv(customFunctionsField.text).toMutableList()
        settings.enableExperimentalModule = experimentalCheckBox.isSelected
    }

    override fun reset() {
        externalVarsField.text = settings.knownExternalVariables.joinToString(", ")
        customFunctionsField.text = settings.customFunctions.joinToString(", ")
        experimentalCheckBox.isSelected = settings.enableExperimentalModule
    }

    private fun parseCsv(text: String): List<String> =
        text.split(",").map { it.trim() }.filter { it.isNotEmpty() }.distinct()
}
