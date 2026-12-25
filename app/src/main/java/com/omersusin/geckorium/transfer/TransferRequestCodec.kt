package com.omersusin.geckorium.transfer

import com.omersusin.geckorium.core.MigrationOptions
import com.omersusin.geckorium.core.capability.EngineKind
import com.omersusin.geckorium.core.capability.TransferCategory
import com.omersusin.geckorium.core.storage.HistoryExtensionDecision
import org.json.JSONArray
import org.json.JSONObject

/**
 * Keeps the small, non-secret description of a transfer that is waiting for
 * Android's notification permission dialog. Granting a runtime permission can
 * kill the process before the ActivityResult arrives, so the request has to
 * survive outside the Activity.
 */
internal object TransferRequestCodec {

    fun encode(request: TransferRequest): String = JSONObject().apply {
        put("source", JSONObject().apply {
            put("package", request.source.packageName)
            put("label", request.source.label)
            put("engine", request.source.engine.name)
            request.source.sourceAdapterId?.let { put("adapter", it) }
        })
        put("target", JSONObject().apply {
            put("package", request.target.packageName)
            put("label", request.target.label)
            put("engine", request.target.engine.name)
            request.target.sourceAdapterId?.let { put("adapter", it) }
        })
        put("categories", JSONArray().apply {
            request.options.categories.forEach { put(it.name) }
        })
        put("excluded", JSONArray().apply {
            request.options.excludedExtensionIds.forEach { put(it) }
        })
        put("fullBackupHash", request.options.fullBackupHash)
        put("decisions", JSONArray().apply {
            request.extensionDecisions.forEach { decision ->
                put(JSONObject().apply {
                    put("extensionId", decision.extensionId)
                    put("name", decision.name)
                    put("decision", decision.decision)
                    put("reason", decision.reason)
                })
            }
        })
    }.toString()

    fun decode(raw: String?): TransferRequest? {
        if (raw.isNullOrBlank()) return null
        return try {
            val root = JSONObject(raw)
            val source = decodeBrowser(root.optJSONObject("source")) ?: return null
            val target = decodeBrowser(root.optJSONObject("target")) ?: return null
            val categories = root.optJSONArray("categories").strings()
                .mapNotNull { name -> TransferCategory.entries.firstOrNull { it.name == name } }
                .toSet()
            val excluded = root.optJSONArray("excluded").strings().filter { it.isNotBlank() }.toSet()
            val decisions = ArrayList<HistoryExtensionDecision>()
            val array = root.optJSONArray("decisions")
            if (array != null) {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val id = item.optString("extensionId").takeIf { it.isNotBlank() } ?: continue
                    val decision = item.optString("decision").takeIf { it.isNotBlank() } ?: continue
                    decisions.add(
                        HistoryExtensionDecision(
                            extensionId = id,
                            name = item.optString("name"),
                            decision = decision,
                            reason = item.optString("reason")
                        )
                    )
                }
            }
            TransferRequest(
                source = source,
                target = target,
                options = MigrationOptions(
                    categories = categories,
                    excludedExtensionIds = excluded,
                    fullBackupHash = root.optBoolean("fullBackupHash", false)
                ),
                extensionDecisions = decisions
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun decodeBrowser(json: JSONObject?): BrowserRef? {
        if (json == null) return null
        val pkg = json.optString("package").takeIf { it.isNotBlank() } ?: return null
        val engine = EngineKind.entries.firstOrNull { it.name == json.optString("engine") } ?: return null
        return BrowserRef(
            packageName = pkg,
            label = json.optString("label").ifBlank { pkg },
            engine = engine,
            sourceAdapterId = json.optString("adapter").takeIf { it.isNotBlank() }
        )
    }

    private fun JSONArray?.strings(): List<String> {
        if (this == null) return emptyList()
        val out = ArrayList<String>(length())
        for (i in 0 until length()) out.add(optString(i))
        return out
    }
}
