package net.stefanfuchs.jslt.intellij.language

import com.intellij.lang.annotation.AnnotationHolder
import com.intellij.lang.annotation.Annotator
import com.intellij.lang.annotation.HighlightSeverity
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiErrorElement
import com.intellij.psi.PsiRecursiveElementWalkingVisitor
import com.intellij.psi.TokenType
import com.intellij.psi.util.childrenOfType
import com.intellij.psi.util.elementType
import com.schibsted.spt.data.jslt.impl.BuiltinFunctions
import com.schibsted.spt.data.jslt.impl.ExperimentalModule
import net.stefanfuchs.jslt.intellij.language.execution.JsltExecutionSettings
import net.stefanfuchs.jslt.intellij.language.psi.*


class JsltAnnotator : Annotator {
    override fun annotate(element: PsiElement, holder: AnnotationHolder) {
        when (element) {
            is PsiErrorElement -> annotateError(element, holder)
            is JsltVariableUsage -> annotateVariableUsage(element, holder)
            is JsltLetVariableDecl -> annotateLetVariableDecl(element, holder)
            is JsltFunctionName -> annotateFunctionName(element, holder)
            is JsltFunctionDeclNameDecl -> annotateFunctionDeclNameDecl(element, holder)
            is JsltFunctionDeclParamDecl -> annotateFunctionDeclParamDecl(element, holder)
            is JsltImportDeclaration -> annotateImportDecl(element, holder)
            is JsltPair -> annotatePair(element, holder)
            is JsltFunctionCall -> annotateFunctionCall(element, holder)
            is JsltIfStatement -> annotateIfStatement(element, holder)
            is JsltComparativeExpr -> annotateComparativeExpr(element, holder)
            is JsltAdditiveExpr -> annotateAdditiveExpr(element, holder)
        }

        // Check for BAD_CHARACTER tokens
        if (element.node.elementType == TokenType.BAD_CHARACTER) {
            if (element.text == "\\") {
                holder
                    .newAnnotation(
                        HighlightSeverity.ERROR,
                        "Unescaped backslash in JSLT string (use '\\\\' for regex escapes like '\\\\d')"
                    )
                    .withFix(ReplaceWithExpressionQuickFix("Escape backslash ('\\\\')", element, "\\\\"))
                    .create()
            } else {
                holder
                    .newAnnotation(HighlightSeverity.ERROR, "Unexpected character: '${element.text}'")
                    .create()
            }
        }
    }

    private fun annotateError(element: PsiErrorElement, holder: AnnotationHolder) {
        val errorDesc = element.errorDescription
        // Provide more meaningful error messages
        val message = when {
            errorDesc.contains("expected") -> {
                // Try to improve the message
                errorDesc.replace("IDENT", "identifier")
                    .replace("LPAREN", "'('")
                    .replace("RPAREN", "')'")
                    .replace("LBRACE", "'{'")
                    .replace("RBRACE", "'}'")
                    .replace("LBRACKET", "'['")
                    .replace("RBRACKET", "']'")
                    .replace("COMMA", "','")
                    .replace("COLON", "':'")
                    .replace("SEMICOLON", "';'")
            }
            else -> errorDesc
        }
        
        holder
            .newAnnotation(HighlightSeverity.ERROR, message)
            .create()
    }

    private fun annotateVariableUsage(element: JsltVariableUsage, holder: AnnotationHolder) {
        val varDecl = element.reference.resolve()
        if (varDecl == null) {
            val varName = element.name ?: element.text.removePrefix("$")
            val settings = JsltExecutionSettings.getInstance(element.project)
            if (varName in settings.knownExternalVariables) {
                holder
                    .newAnnotation(HighlightSeverity.INFORMATION, "External runtime variable")
                    .range(element.textRange)
                    .textAttributes(JsltSyntaxHighlighter.GLOBAL_VARIABLE)
                    .create()
            } else {
                holder.newAnnotation(HighlightSeverity.WARNING, "Unknown variable")
                    .withFix(CreateLetVariableQuickFix(varName))
                    .create()
            }
        } else if (varDecl.elementType == JsltTypes.FUNCTION_DECL_PARAM_DECL) {
            holder
                .newAnnotation(HighlightSeverity.INFORMATION, "Function parameter")
                .range(element.textRange)
                .textAttributes(JsltSyntaxHighlighter.PARAMETER)
                .create()
        } else {
            val letAssignment = varDecl.parent
            if (letAssignment.parent !is JsltFile) {
                holder
                    .newAnnotation(HighlightSeverity.INFORMATION, "Local variable")
                    .range(element.textRange)
                    .textAttributes(JsltSyntaxHighlighter.LOCAL_VARIABLE)
                    .create()
            }
        }
    }

    private fun annotateLetVariableDecl(element: JsltLetVariableDecl, holder: AnnotationHolder) {
        val letAssignment = element.parent
        val nameCount = letAssignment.parent.childrenOfType<JsltLetAssignment>().count { it.name == element.name }
        if (nameCount > 1) {
            holder
                .newAnnotation(HighlightSeverity.ERROR, "Duplicate variable declaration")
                .create()
        } else {
            if (isShadowingOuterVariable(element)) {
                holder
                    .newAnnotation(HighlightSeverity.WEAK_WARNING, "Variable '${element.name}' shadows an outer declaration")
                    .create()
            }
            // Check if variable is unused
            if (!isVariableUsed(element)) {
                holder
                    .newAnnotation(HighlightSeverity.WARNING, "Unused variable '${element.name}'")
                    .withFix(RemoveUnusedElementQuickFix("Remove unused variable '${element.name}'", letAssignment))
                    .create()
            }
        }
    }

    private fun annotateFunctionName(element: JsltFunctionName, holder: AnnotationHolder) {
        val funcDecl = element.reference.resolve()
        if (funcDecl !is JsltFunctionDeclNameDecl) {
            val funcName = element.name ?: ""
            // Check if it's a built-in function (from JSLT library or our documentation)
            val isBuiltinFromLibrary = funcName in BuiltinFunctions.functions.keys
            val isDocumented = JsltBuiltinFunctionDocumentation.getDocumentation(funcName) != null
            val isCustomFunc = funcName in JsltExecutionSettings.getInstance(element.project).customFunctions
            
            if (isBuiltinFromLibrary || isDocumented || isCustomFunc) {
                val doc = JsltBuiltinFunctionDocumentation.getDocumentation(funcName)
                    ?: if (isCustomFunc) "Custom Java function" else "Built-in function"
                holder
                    .newAnnotation(HighlightSeverity.INFORMATION, doc)
                    .range(element.textRange)
                    .textAttributes(JsltSyntaxHighlighter.BUILDIN_FUNCTION_NAME)
                    .create()
            } else {
                if (element.firstChild.elementType == JsltTypes.IDENT) {
                    val funcCall = element.parent as? JsltFunctionCall
                    val argCount = funcCall?.exprList?.size ?: 0
                    val funcNameStr = element.name ?: ""
                    val builder = holder.newAnnotation(HighlightSeverity.WARNING, "Undefined function")
                    if (funcNameStr.isNotEmpty()) {
                        builder.withFix(CreateFunctionQuickFix(funcNameStr, argCount))
                    }
                    builder.create()
                } else {
                    val importAlias = element.importAlias
                    val importDecl = element
                        .containingFile
                        .childrenOfType<JsltImportDeclarations>()
                        .firstOrNull()
                        ?.importDeclarationList
                        ?.firstOrNull { it.name == importAlias }
                    if (importDecl == null) {
                        holder
                            .newAnnotation(HighlightSeverity.ERROR, "Undefined import alias $importAlias")
                            .create()
                    } else {
                        val importedFile = importDecl.node.findChildByType(JsltTypes.IMPORT_FILE_STRING)?.text
                        val isExperimentalImport = importedFile?.removeSurrounding("\"") == ExperimentalModule.URI
                        if (isExperimentalImport && ExperimentalModule().getCallable(funcName) != null) {
                            holder
                                .newAnnotation(HighlightSeverity.INFORMATION, "Experimental module function")
                                .range(element.textRange)
                                .textAttributes(JsltSyntaxHighlighter.BUILDIN_FUNCTION_NAME)
                                .create()
                        } else {
                            holder
                                .newAnnotation(HighlightSeverity.ERROR, "Function not found in imported file $importedFile")
                                .create()
                        }
                    }
                }

            }
        }
    }

    private fun annotateFunctionDeclNameDecl(element: JsltFunctionDeclNameDecl, holder: AnnotationHolder) {
        val nameCount = element.containingFile.childrenOfType<JsltFunctionDecl>().count { it.name == element.name }
        if (nameCount > 1) {
            holder.newAnnotation(HighlightSeverity.ERROR, "Duplicate function declaration").create()
        } else {
            // Check if function is unused
            if (!isFunctionUsed(element)) {
                val funcDecl = element.parent
                val builder = holder
                    .newAnnotation(HighlightSeverity.WARNING, "Unused function '${element.name}'")
                if (funcDecl != null) {
                    builder.withFix(RemoveUnusedElementQuickFix("Remove unused function '${element.name}'", funcDecl))
                }
                builder.create()
            }
        }
    }

    private fun annotateFunctionDeclParamDecl(element: JsltFunctionDeclParamDecl, holder: AnnotationHolder) {
        val paramNameCount = (element.parent as JsltFunctionDeclParamList)
            .functionDeclParamDeclList
            .count { it.name == element.name }
        if (paramNameCount > 1) {
            holder.newAnnotation(HighlightSeverity.ERROR, "Duplicate parameter declaration").create()
        } else {
            // Check if parameter is unused
            if (!isParameterUsed(element)) {
                holder
                    .newAnnotation(HighlightSeverity.WARNING, "Unused parameter '${element.name}'")
                    .create()
            }
        }
    }

    private fun annotateImportDecl(element: JsltImportDeclaration, holder: AnnotationHolder) {
        val importString = element.node.findChildByType(JsltTypes.IMPORT_FILE_STRING)?.text?.removeSurrounding("\"")
        val isExperimentalImport = importString == ExperimentalModule.URI
        val resolvedFile = element.reference.resolve() as? JsltFile
        if (!isExperimentalImport && resolvedFile == null) {
            holder
                .newAnnotation(HighlightSeverity.ERROR, "Referenced import file not found!")
                .range(element.reference.absoluteRange)
                .create()
        } else if (resolvedFile != null && hasCircularImport(element.containingFile as? JsltFile, resolvedFile)) {
            holder
                .newAnnotation(HighlightSeverity.ERROR, "Circular import detected")
                .range(element.reference.absoluteRange)
                .create()
        }
        val aliasCount = element.parent.children.count { (it as JsltImportDeclaration).name == element.name }
        if (aliasCount > 1) {
            holder
                .newAnnotation(HighlightSeverity.ERROR, "Duplicate import alias")
                .range(element.nameIdentifier!!.textRange)
                .create()
        } else {
            // Check if import alias is unused
            if (!isImportAliasUsed(element)) {
                holder
                    .newAnnotation(HighlightSeverity.WARNING, "Unused import alias '${element.name}'")
                    .range(element.nameIdentifier!!.textRange)
                    .withFix(RemoveUnusedElementQuickFix("Remove unused import '${element.name}'", element))
                    .create()
            }
        }
    }

    private fun hasCircularImport(origin: JsltFile?, target: JsltFile): Boolean {
        if (origin == null) return false
        if (origin == target) return true
        val visited = mutableSetOf<JsltFile>(origin)
        val queue = ArrayDeque<JsltFile>()
        queue.add(target)
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            if (!visited.add(current)) continue
            val imports = current.childrenOfType<JsltImportDeclarations>()
                .firstOrNull()
                ?.importDeclarationList
                .orEmpty()
            for (imp in imports) {
                val next = imp.reference.resolve() as? JsltFile ?: continue
                if (next == origin) return true
                if (next !in visited) queue.add(next)
            }
        }
        return false
    }

    private fun annotatePair(element: JsltPair, holder: AnnotationHolder) {
        val elemParent = element.parent
        if (elemParent is JsltPairs) {
            val keyCount = elemParent
                .pairList
                .map { it.exprList.first().text }
                .count { it == element.exprList.first().text }
            if (keyCount > 1) {
                holder
                    .newAnnotation(HighlightSeverity.ERROR, "Duplicate key")
                    .range(element.exprList.first().textRange)
                    .create()
            }
        }
    }

    private fun annotateFunctionCall(element: JsltFunctionCall, holder: AnnotationHolder) {
        val functionName = element.functionName
        val funcDecl = functionName.reference.resolve()
        val callArgCount = element.exprList.size
        
        // Check if it's a user-defined function (not a built-in)
        if (funcDecl is JsltFunctionDeclNameDecl) {
            val functionDecl = funcDecl.parent as? JsltFunctionDecl
            if (functionDecl != null) {
                val declaredParamCount = functionDecl.functionDeclParamList?.functionDeclParamDeclList?.size ?: 0
                
                if (declaredParamCount != callArgCount) {
                    holder
                        .newAnnotation(
                            HighlightSeverity.ERROR, 
                            "Function '${functionName.name}' expects $declaredParamCount parameter(s), but $callArgCount provided"
                        )
                        .range(element.textRange)
                        .create()
                }
            }
        } else {
            // Check built-in functions via unified JsltBuiltinFunctions registry
            val funcName = functionName.name ?: return
            val spec = JsltBuiltinFunctions.getSpec(funcName)
            if (spec != null && !spec.arity.isValid(callArgCount)) {
                holder
                    .newAnnotation(HighlightSeverity.ERROR, spec.arity.errorMessage(funcName, callArgCount))
                    .range(element.textRange)
                    .create()
            }
        }
    }

    private fun isVariableUsed(variableDecl: JsltLetVariableDecl): Boolean {
        val varName = variableDecl.name ?: return true
        val file = variableDecl.containingFile
        
        var isUsed = false
        file.accept(object : PsiRecursiveElementWalkingVisitor() {
            override fun visitElement(element: PsiElement) {
                if (element is JsltVariableUsage && element.name == varName) {
                    val resolved = element.reference.resolve()
                    if (resolved == variableDecl) {
                        isUsed = true
                        stopWalking()
                    }
                }
                super.visitElement(element)
            }
        })
        
        return isUsed
    }

    private fun isFunctionUsed(functionDecl: JsltFunctionDeclNameDecl): Boolean {
        val funcName = functionDecl.name ?: return true
        val file = functionDecl.containingFile
        
        var isUsed = false
        file.accept(object : PsiRecursiveElementWalkingVisitor() {
            override fun visitElement(element: PsiElement) {
                if (element is JsltFunctionName && element.name == funcName) {
                    val resolved = element.reference.resolve()
                    if (resolved == functionDecl) {
                        isUsed = true
                        stopWalking()
                    }
                }
                super.visitElement(element)
            }
        })
        
        return isUsed
    }

    private fun isParameterUsed(paramDecl: JsltFunctionDeclParamDecl): Boolean {
        val paramName = paramDecl.name ?: return true
        val functionDecl = paramDecl.parent?.parent as? JsltFunctionDecl ?: return true
        
        var isUsed = false
        functionDecl.accept(object : PsiRecursiveElementWalkingVisitor() {
            override fun visitElement(element: PsiElement) {
                if (element is JsltVariableUsage && element.name == paramName) {
                    val resolved = element.reference.resolve()
                    if (resolved == paramDecl) {
                        isUsed = true
                        stopWalking()
                    }
                }
                super.visitElement(element)
            }
        })
        
        return isUsed
    }

    private fun isImportAliasUsed(importDecl: JsltImportDeclaration): Boolean {
        val aliasName = importDecl.name ?: return true
        val file = importDecl.containingFile
        
        var isUsed = false
        file.accept(object : PsiRecursiveElementWalkingVisitor() {
            override fun visitElement(element: PsiElement) {
                if (element is JsltFunctionName && element.importAlias == aliasName) {
                    isUsed = true
                    stopWalking()
                }
                super.visitElement(element)
            }
        })
        
        return isUsed
    }

    private fun isShadowingOuterVariable(variableDecl: JsltLetVariableDecl): Boolean {
        val varName = variableDecl.name ?: return false
        val letAssignment = variableDecl.parent as? JsltLetAssignment ?: return false
        var ancestor = letAssignment.parent?.parent
        while (ancestor != null) {
            if (ancestor is JsltFile ||
                ancestor is JsltFunctionBody ||
                ancestor is JsltObjectBody ||
                ancestor is JsltArrayForBody ||
                ancestor is JsltObjectComprehensionForBody
            ) {
                val outerLet = ancestor.childrenOfType<JsltLetAssignment>()
                    .firstOrNull { it != letAssignment && it.name == varName }
                if (outerLet != null) return true
            }
            if (ancestor is JsltFunctionDecl) {
                val outerParam = ancestor.functionDeclParamList?.functionDeclParamDeclList
                    ?.firstOrNull { it.name == varName }
                if (outerParam != null) return true
            }
            ancestor = ancestor.parent
        }
        return false
    }

    private fun annotateIfStatement(element: JsltIfStatement, holder: AnnotationHolder) {
        if (element.elseIfBranchList.isNotEmpty()) return
        val elseBranch = element.elseBranch ?: return
        val thenText = element.functionBody?.text?.trim() ?: return
        val elseText = elseBranch.functionBody?.text?.trim() ?: return
        if (thenText == "true" && elseText == "false") {
            val condText = element.parenthesisExpr?.expr?.text?.trim() ?: return
            holder
                .newAnnotation(HighlightSeverity.WEAK_WARNING, "Redundant if-else can be simplified to 'boolean($condText)'")
                .range(element.textRange)
                .withFix(ReplaceWithExpressionQuickFix("Simplify to 'boolean($condText)'", element, "boolean($condText)"))
                .create()
        }
    }

    private fun annotateComparativeExpr(element: JsltComparativeExpr, holder: AnnotationHolder) {
        if (element.comparator?.text != "==") return
        val exprs = element.additiveExprList
        if (exprs.size != 2) return
        val leftText = exprs[0].text.trim()
        val rightText = exprs[1].text.trim()
        val sizeExprText = when {
            rightText == "0" -> leftText
            leftText == "0" -> rightText
            else -> return
        }
        val sizeCall = com.intellij.psi.util.PsiTreeUtil.findChildOfType(
            if (rightText == "0") exprs[0] else exprs[1],
            JsltFunctionCall::class.java,
            false
        ) ?: return
        if (sizeCall.text.trim() == sizeExprText &&
            sizeCall.functionName.name == "size" &&
            sizeCall.exprList.size == 1
        ) {
            val argText = sizeCall.exprList[0].text.trim()
            holder
                .newAnnotation(HighlightSeverity.WEAK_WARNING, "Redundant size check can be simplified to 'not($argText)'")
                .range(element.textRange)
                .withFix(ReplaceWithExpressionQuickFix("Simplify to 'not($argText)'", element, "not($argText)"))
                .create()
        }
    }

    private fun annotateAdditiveExpr(element: JsltAdditiveExpr, holder: AnnotationHolder) {
        val operators = element.additiveOperatorList
        val operands = element.multiplicativeExprList
        if (operators.isEmpty() || operands.size < 2) return

        for (i in operators.indices) {
            if (operators[i].text != "+") continue
            val leftObj = com.intellij.psi.util.PsiTreeUtil.findChildOfType(operands[i], JsltObject::class.java, false)
            val rightObj = com.intellij.psi.util.PsiTreeUtil.findChildOfType(operands.getOrNull(i + 1), JsltObject::class.java, false)
            if (leftObj == null || rightObj == null) continue
            if (leftObj.text.trim() != operands[i].text.trim() || rightObj.text.trim() != operands[i + 1].text.trim()) continue

            val leftKeys = extractObjectKeys(leftObj)
            val rightKeys = extractObjectKeys(rightObj)
            val overlap = leftKeys.intersect(rightKeys)
            if (overlap.isNotEmpty()) {
                holder
                    .newAnnotation(
                        HighlightSeverity.WEAK_WARNING,
                        "JSLT object '+' is left-biased: left key(s) ${overlap.joinToString(", ") { "'$it'" }} take precedence over right"
                    )
                    .range(operators[i].textRange)
                    .create()
            }
        }
    }

    private fun extractObjectKeys(obj: JsltObject): Set<String> {
        val pairs = obj.objectBody?.pairs ?: return emptySet()
        return pairs.pairList.mapNotNull { it.exprList.firstOrNull()?.text?.trim()?.removeSurrounding("\"") }.toSet()
    }

}
