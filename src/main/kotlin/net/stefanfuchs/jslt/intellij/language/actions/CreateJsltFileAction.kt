package net.stefanfuchs.jslt.intellij.language.actions

import com.intellij.ide.actions.CreateFileFromTemplateAction
import com.intellij.ide.actions.CreateFileFromTemplateDialog
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.psi.PsiDirectory
import net.stefanfuchs.jslt.intellij.language.JsltFileType

class CreateJsltFileAction : CreateFileFromTemplateAction(
    "JSLT File",
    "Create a new JSLT transformation file",
    JsltFileType.INSTANCE.icon
), DumbAware {

    override fun buildDialog(project: Project, directory: PsiDirectory, builder: CreateFileFromTemplateDialog.Builder) {
        builder
            .setTitle("New JSLT File")
            .addKind("Empty JSLT File", JsltFileType.INSTANCE.icon, "JSLT File")
            .addKind("Object Transform", JsltFileType.INSTANCE.icon, "JSLT Object Transform")
            .addKind("Apache Camel Transform", JsltFileType.INSTANCE.icon, "JSLT Apache Camel Transform")
            .addKind("Filter & Omit Fields", JsltFileType.INSTANCE.icon, "JSLT Filter and Omit")
    }

    override fun getActionName(directory: PsiDirectory, newName: String, templateName: String): String =
        "Create JSLT File $newName"
}
