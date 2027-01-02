package com.r7studio.r7ai

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class Project(val id: String, val name: String, val note: String)
data class Saved(val id: String, val title: String, val project: String, val time: Long, val body: JSONArray)

object Store {
    fun newId() = UUID.randomUUID().toString()
    private fun dir(c: Context) = File(c.filesDir, "chats").apply { mkdirs() }

    fun save(c: Context, id: String, project: String, messages: List<Msg>) {
        if (messages.isEmpty()) return
        val body = JSONArray()
        messages.forEach {
            body.put(JSONObject().put("me", it.me).put("text", it.text).put("tag", it.tag).put("extra", it.extra))
        }
        File(dir(c), "$id.json").writeText(JSONObject().put("title", messages.first().text.take(40))
            .put("project", project).put("time", System.currentTimeMillis()).put("body", body).toString())
    }

    fun chats(c: Context) = dir(c).listFiles().orEmpty().mapNotNull { f ->
        runCatching {
            val o = JSONObject(f.readText())
            Saved(f.nameWithoutExtension, o.getString("title"), o.getString("project"),
                o.getLong("time"), o.getJSONArray("body"))
        }.getOrNull()
    }.sortedByDescending { it.time }

    fun delete(c: Context, id: String) { File(dir(c), "$id.json").delete() }

    fun projects(c: Context): List<Project> = runCatching {
        val a = JSONArray(File(c.filesDir, "projects.json").readText())
        List(a.length()) { a.getJSONObject(it).let { o -> Project(o.getString("id"), o.getString("name"), o.getString("note")) } }
    }.getOrDefault(emptyList())

    fun saveProjects(c: Context, list: List<Project>) {
        val a = JSONArray()
        list.forEach { a.put(JSONObject().put("id", it.id).put("name", it.name).put("note", it.note)) }
        File(c.filesDir, "projects.json").writeText(a.toString())
    }
}
