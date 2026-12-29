package dev.runplan.app.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/**
 * JSON with the parts of Android's org.json that [Store] was written with, for every phone. Reads
 * what org.json wrote (it stores 28.0 as 28) and refuses numbers that aren't finite, as it did.
 */
class JSONObject private constructor(private val map: LinkedHashMap<String, JsonElement>) {
    constructor() : this(LinkedHashMap())
    constructor(text: String) : this(LinkedHashMap(Json.parseToJsonElement(text) as JsonObject))
    internal constructor(o: JsonObject) : this(LinkedHashMap(o))

    fun put(key: String, value: Any): JSONObject { map[key] = element(value); return this }

    fun has(key: String) = key in map
    fun isNull(key: String) = map[key].let { it == null || it is JsonNull }
    fun keys(): Iterator<String> = map.keys.iterator()

    private fun need(key: String): JsonElement = map[key] ?: throw IllegalArgumentException("No value for $key")
    fun getString(key: String): String = need(key).string()
    fun getDouble(key: String): Double = need(key).double()
    fun getLong(key: String): Long = need(key).long()
    fun getInt(key: String): Int = need(key).long().toInt()
    fun getJSONObject(key: String): JSONObject = JSONObject(need(key) as JsonObject)
    fun getJSONArray(key: String): JSONArray = JSONArray(need(key) as JsonArray)

    fun optString(key: String, default: String = ""): String = if (isNull(key)) default else getString(key)
    fun optBoolean(key: String, default: Boolean = false): Boolean = (map[key] as? JsonPrimitive)?.booleanOrNull ?: default
    fun optInt(key: String, default: Int = 0): Int = if (isNull(key)) default else runCatching { getInt(key) }.getOrDefault(default)
    fun optLong(key: String, default: Long = 0): Long = if (isNull(key)) default else runCatching { getLong(key) }.getOrDefault(default)
    fun optJSONObject(key: String): JSONObject? = (map[key] as? JsonObject)?.let { JSONObject(it) }
    fun optJSONArray(key: String): JSONArray? = (map[key] as? JsonArray)?.let { JSONArray(it) }

    internal fun toElement() = JsonObject(map)
    override fun toString() = toElement().toString()

    companion object { val Null: Any = JsonNull }
}

class JSONArray internal constructor(items: List<JsonElement>) {
    private val list = ArrayList(items)

    constructor() : this(emptyList<JsonElement>())
    constructor(items: Collection<Any>) : this(items.map { element(it) })

    fun put(value: Any): JSONArray { list += element(value); return this }
    fun length() = list.size
    fun isNull(i: Int) = list[i] is JsonNull
    fun getString(i: Int): String = list[i].string()
    fun getDouble(i: Int): Double = list[i].double()
    fun getLong(i: Int): Long = list[i].long()
    fun getInt(i: Int): Int = list[i].long().toInt()
    fun getJSONObject(i: Int): JSONObject = JSONObject(list[i] as JsonObject)

    internal fun toElement() = JsonArray(list)
    override fun toString() = toElement().toString()
}

private fun element(v: Any): JsonElement = when (v) {
    is JsonElement -> v
    is JSONObject -> v.toElement()
    is JSONArray -> v.toElement()
    is String -> JsonPrimitive(v)
    is Boolean -> JsonPrimitive(v)
    is Double -> { require(v.isFinite()) { "JSON can't hold $v" }; JsonPrimitive(v) }
    is Number -> JsonPrimitive(v)
    else -> throw IllegalArgumentException("Can't store $v")
}

private fun JsonElement.string(): String {
    require(this is JsonPrimitive && this !is JsonNull) { "Not a value: $this" }
    return content
}

private fun JsonElement.double(): Double = string().toDouble()
private fun JsonElement.long(): Long = string().let { it.toLongOrNull() ?: it.toDouble().toLong() }
