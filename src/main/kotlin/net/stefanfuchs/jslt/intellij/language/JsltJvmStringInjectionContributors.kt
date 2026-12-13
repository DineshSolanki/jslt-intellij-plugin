package net.stefanfuchs.jslt.intellij.language

import com.intellij.lang.injection.general.Injection
import com.intellij.lang.injection.general.LanguageInjectionContributor
import com.intellij.lang.injection.general.SimpleInjection
import com.intellij.psi.ElementManipulators
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiLanguageInjectionHost

/**
 * Injects JSLT into Kotlin string literals and multiline raw strings (`"""`)
 * whose content starts with `// JSLT`.
 */
class JsltKotlinLanguageInjectionContributor : LanguageInjectionContributor {

    override fun getInjection(context: PsiElement): Injection? {
        if (context !is PsiLanguageInjectionHost) return null
        if (!context.javaClass.name.endsWith("KtStringTemplateExpression")) return null
        val range = ElementManipulators.getValueTextRange(context)
        val innerText = range.substring(context.text)
        return if (innerText.trimStart().startsWith("// JSLT")) {
            SimpleInjection(JsltLanguage, "", "", null)
        } else {
            null
        }
    }
}

/**
 * Injects JSLT into Scala string literals and multiline strings (`"""`)
 * whose content starts with `// JSLT`.
 */
class JsltScalaLanguageInjectionContributor : LanguageInjectionContributor {

    override fun getInjection(context: PsiElement): Injection? {
        if (context !is PsiLanguageInjectionHost) return null
        val className = context.javaClass.name
        if (!className.endsWith("ScStringLiteralImpl") && !className.endsWith("ScInterpolatedStringLiteralImpl")) {
            return null
        }
        val range = ElementManipulators.getValueTextRange(context)
        val innerText = range.substring(context.text)
        return if (innerText.trimStart().startsWith("// JSLT")) {
            SimpleInjection(JsltLanguage, "", "", null)
        } else {
            null
        }
    }
}
