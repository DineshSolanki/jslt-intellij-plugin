package net.stefanfuchs.jslt.intellij.language

import com.intellij.lang.injection.InjectedLanguageManager
import com.intellij.openapi.roots.ProjectRootManager
import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiManager
import com.intellij.psi.PsiReferenceBase

class JsltImportDeclarationReference(element: PsiElement, textRange: TextRange) :
    PsiReferenceBase<PsiElement?>(element, textRange) {

    private val refFilename = element.text.substring(textRange.startOffset, textRange.endOffset)

    override fun resolve(): PsiElement? {
        val project = element.project

        // Support `classpath:...` imports across project source/resource roots
        if (refFilename.startsWith("classpath:")) {
            val cpPath = refFilename.removePrefix("classpath:").trimStart('/')
            val roots = ProjectRootManager.getInstance(project).contentSourceRoots
            for (root in roots) {
                val found = root.findFileByRelativePath(cpPath)
                if (found != null) {
                    return PsiManager.getInstance(project).findFile(found)
                }
            }
            return null
        }

        val containingFile =
            if (InjectedLanguageManager
                    .getInstance(project)
                    .isInjectedFragment(element.containingFile)
            ) {
                InjectedLanguageManager
                    .getInstance(project)
                    .getInjectionHost(element)
                    ?.containingFile
            } else {
                element.containingFile
            }

        val referencedFile = containingFile?.parent?.virtualFile?.findFileByRelativePath(refFilename)

        return if (referencedFile != null) {
            PsiManager.getInstance(project).findFile(referencedFile)
        } else {
            null
        }
    }
}
