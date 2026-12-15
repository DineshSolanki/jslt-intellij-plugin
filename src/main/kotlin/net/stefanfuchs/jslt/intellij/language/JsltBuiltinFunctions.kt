package net.stefanfuchs.jslt.intellij.language

import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets

/**
 * Single source of truth for JSLT built-in function metadata:
 * signatures, parameter lists, arity rules, and documentation.
 * Based on https://github.com/schibsted/jslt/blob/master/functions.md
 */
object JsltBuiltinFunctions {

    data class ParamSpec(
        val name: String,
        val optional: Boolean = false,
        val variadic: Boolean = false
    ) {
        fun display(): String = buildString {
            if (variadic) append("...")
            append(name)
            if (optional) append("?")
        }
    }

    sealed class ArityRule {
        abstract fun isValid(count: Int): Boolean
        abstract fun errorMessage(funcName: String, actualCount: Int): String

        data class Fixed(val count: Int) : ArityRule() {
            override fun isValid(count: Int) = count == this.count
            override fun errorMessage(funcName: String, actualCount: Int) =
                "Function '$funcName' expects $count parameter(s), but $actualCount provided"
        }

        data class Range(val min: Int, val max: Int) : ArityRule() {
            override fun isValid(count: Int) = count in min..max
            override fun errorMessage(funcName: String, actualCount: Int) =
                "Function '$funcName' expects $min-$max parameter(s), but $actualCount provided"
        }

        data class Variadic(val minParams: Int) : ArityRule() {
            override fun isValid(count: Int) = count >= minParams
            override fun errorMessage(funcName: String, actualCount: Int) =
                "Function '$funcName' requires at least $minParams parameter(s), but $actualCount provided"
        }

        data class Specific(val allowedCounts: Set<Int>) : ArityRule() {
            override fun isValid(count: Int) = count in allowedCounts
            override fun errorMessage(funcName: String, actualCount: Int): String {
                val countsStr = allowedCounts.sorted().joinToString(" or ")
                return "Function '$funcName' expects $countsStr parameter(s), but $actualCount provided"
            }
        }
    }

    data class BuiltinFunctionSpec(
        val name: String,
        val category: String,
        val params: List<ParamSpec>,
        val returnType: String,
        val arity: ArityRule,
        val description: String,
        val example: String? = null
    ) {
        val signature: String
            get() = "$name(${params.joinToString(", ") { it.display() }}) -> $returnType"

        val hasZeroArgsOnly: Boolean
            get() = arity is ArityRule.Fixed && arity.count == 0
    }

    private val specs: List<BuiltinFunctionSpec> by lazy { loadSpecs() }

    private fun loadSpecs(): List<BuiltinFunctionSpec> {
        val stream = JsltBuiltinFunctions::class.java.getResourceAsStream("/shared/builtins.json")
            ?: error("Missing /shared/builtins.json resource")
        val mapper = JsonMapper.builder().build()
        val root = stream.use { InputStreamReader(it, StandardCharsets.UTF_8).use { reader -> mapper.readTree(reader) } }
        return (0 until root.size()).map { i ->
            val node = root.get(i)
            val paramsNode = node.get("params")
            val params = (0 until paramsNode.size()).map { pIdx ->
                val p = paramsNode.get(pIdx)
                ParamSpec(
                    name = p.get("name").asString(),
                    optional = p.get("optional")?.asBoolean() ?: false,
                    variadic = p.get("variadic")?.asBoolean() ?: false
                )
            }
            BuiltinFunctionSpec(
                name = node.get("name").asString(),
                category = node.get("category").asString(),
                params = params,
                returnType = node.get("returnType").asString(),
                arity = parseArity(node.get("arity")),
                description = node.get("description").asString(),
                example = node.get("example")?.asString()
            )
        }
    }

    private fun parseArity(node: JsonNode): ArityRule {
        return when (node.get("type").asString()) {
            "fixed" -> ArityRule.Fixed(node.get("count").asInt())
            "range" -> ArityRule.Range(node.get("min").asInt(), node.get("max").asInt())
            "variadic" -> ArityRule.Variadic(node.get("min").asInt())
            "specific" -> {
                val counts = node.get("counts")
                val set = (0 until counts.size()).map { counts.get(it).asInt() }.toSet()
                ArityRule.Specific(set)
            }
            else -> ArityRule.Variadic(0)
        }
    }

    private val byName: Map<String, BuiltinFunctionSpec> by lazy { specs.associateBy { it.name } }

    fun getSpec(name: String): BuiltinFunctionSpec? = byName[name]

    fun getAllSpecs(): List<BuiltinFunctionSpec> = specs

    fun getAllFunctionNames(): Set<String> = byName.keys
}
