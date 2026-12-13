package net.stefanfuchs.jslt.intellij.language.ui

import com.intellij.openapi.options.BoundConfigurable
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogPanel
import com.intellij.ui.components.JBTextField
import com.intellij.ui.dsl.builder.AlignX
import com.intellij.ui.dsl.builder.bindSelected
import com.intellij.ui.dsl.builder.bindText
import com.intellij.ui.dsl.builder.panel
import net.stefanfuchs.jslt.intellij.language.execution.JsltExecutionSettings

/**
 * Project-level Settings page (Settings -> Tools -> JSLT Language Support)
 * built with Kotlin UI DSL v2 for IntelliJ New UI consistency.
 */
class JsltConfigurable(project: Project) : BoundConfigurable("JSLT Language Support") {

    private val settings = JsltExecutionSettings.getInstance(project)

    override fun createPanel(): DialogPanel = panel {
        group("Runtime Context and Variables") {
            lateinit var extVarsComponent: JBTextField
            row("Known external variables:") {
                extVarsComponent = textField()
                    .align(AlignX.FILL)
                    .resizableColumn()
                    .bindText(
                        { settings.knownExternalVariables.joinToString(", ") },
                        { text -> settings.knownExternalVariables = parseCsv(text).toMutableList() }
                    )
                    .comment("Comma-separated variable names injected by host runtimes (e.g. headers, exchange)")
                    .component

                button("Apache Camel Preset") {
                    val current = parseCsv(extVarsComponent.text).toMutableSet()
                    current.addAll(JsltExecutionSettings.CAMEL_PRESET_VARIABLES)
                    extVarsComponent.text = current.joinToString(", ")
                }
            }
        }

        group("Custom Functions and Experimental Features") {
            row("Custom Java functions:") {
                textField()
                    .align(AlignX.FILL)
                    .bindText(
                        { settings.customFunctions.joinToString(", ") },
                        { text -> settings.customFunctions = parseCsv(text).toMutableList() }
                    )
                    .comment("Comma-separated custom function names registered via Parser.withFunctions(...)")
            }
            row {
                checkBox("Enable ExperimentalModule (e.g. group-by)")
                    .bindSelected(settings::enableExperimentalModule)
            }
        }
    }

    private fun parseCsv(text: String): List<String> =
        text.split(",").map { it.trim() }.filter { it.isNotEmpty() }.distinct()
}
