package com.lattice.app.data

import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.databind.SerializationFeature
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.fasterxml.jackson.module.kotlin.readValue
import com.lattice.app.domain.Workspace
import java.io.File

/**
 * Persists each investigation as one JSON file in a directory (the app's private storage).
 * Writes go to a temp file first, then rename, so a crash never leaves a half-written workspace.
 */
class WorkspaceStore(private val dir: File) {
    private val json = jacksonObjectMapper()
        .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
        .enable(SerializationFeature.INDENT_OUTPUT)

    init { dir.mkdirs() }

    private fun fileFor(id: String): File {
        require(id.matches(Regex("[A-Za-z0-9_-]{1,64}"))) { "Invalid workspace id: $id" }
        return File(dir, "$id.json")
    }

    fun save(ws: Workspace) {
        val target = fileFor(ws.id)
        val tmp = File(dir, "${ws.id}.json.tmp")
        tmp.writeText(json.writeValueAsString(ws))
        if (!tmp.renameTo(target)) { target.delete(); check(tmp.renameTo(target)) { "Could not save ${ws.id}" } }
    }

    fun load(id: String): Workspace? = fileFor(id).takeIf { it.exists() }?.let { json.readValue<Workspace>(it) }

    fun list(): List<String> = dir.listFiles { f -> f.name.endsWith(".json") }
        ?.map { it.nameWithoutExtension }?.sorted() ?: emptyList()

    fun delete(id: String) = fileFor(id).delete()
}
