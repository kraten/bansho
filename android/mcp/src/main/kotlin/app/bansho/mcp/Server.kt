package app.bansho.mcp

import java.io.BufferedReader
import java.io.PrintStream
import java.io.Writer
import java.util.Base64
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/**
 * The Model Context Protocol over standard input and output: one JSON-RPC
 * message per line in, one per line out. Claude Desktop and Claude Code start
 * the connector and talk to it this way. Anything meant for a person goes to
 * [log], standard error, never to the protocol's own stream.
 */
class Server(
    private val tools: Tools,
    private val log: PrintStream = System.err,
) {
    fun serve(input: BufferedReader, output: Writer) {
        while (true) {
            val line = input.readLine() ?: return
            if (line.isBlank()) continue
            val reply = handle(line) ?: continue
            output.write(reply.toString())
            output.write("\n")
            output.flush()
        }
    }

    /** The reply to one message, or null when it needs none. */
    fun handle(line: String): JsonElement? {
        val message = try {
            Json.parseToJsonElement(line)
        } catch (broken: SerializationException) {
            return failure(JsonNull, PARSE_ERROR, "That was not JSON.")
        } catch (broken: IllegalArgumentException) {
            return failure(JsonNull, PARSE_ERROR, "That was not JSON.")
        }
        if (message !is JsonObject) return failure(JsonNull, INVALID_REQUEST, "Send one JSON object per line.")
        val id = message["id"]
        val method = (message["method"] as? JsonPrimitive)?.content
        if (method == null) {
            // A reply to something this server never asks: nothing to do.
            return null
        }
        // A notification has no id and gets no answer.
        if (id == null) return null
        val params = message["params"] as? JsonObject ?: JsonObject(emptyMap())
        return try {
            when (method) {
                "initialize" -> success(id, initialize(params))
                "ping" -> success(id, JsonObject(emptyMap()))
                "tools/list" -> success(id, buildJsonObject { put("tools", JsonArray(tools.all.map(::describe))) })
                "tools/call" -> success(id, call(params))
                "resources/list" -> success(id, buildJsonObject { put("resources", JsonArray(emptyList())) })
                "prompts/list" -> success(id, buildJsonObject { put("prompts", JsonArray(emptyList())) })
                else -> failure(id, METHOD_NOT_FOUND, "This server does not do $method.")
            }
        } catch (failure: RuntimeException) {
            log.println("bansho-mcp: $method failed: $failure")
            failure.printStackTrace(log)
            failure(id, INTERNAL_ERROR, "Something went wrong: ${failure.message}")
        }
    }

    private fun initialize(params: JsonObject): JsonObject {
        val asked = (params["protocolVersion"] as? JsonPrimitive)?.content
        return buildJsonObject {
            put("protocolVersion", if (asked in VERSIONS) asked else VERSIONS.first())
            putJsonObject("capabilities") { putJsonObject("tools") { put("listChanged", false) } }
            putJsonObject("serverInfo") {
                put("name", "bansho")
                put("title", "Bansho")
                put("version", VERSION)
            }
            put("instructions", INSTRUCTIONS)
        }
    }

    private fun call(params: JsonObject): JsonObject {
        val name = (params["name"] as? JsonPrimitive)?.content ?: throw IllegalArgumentException("tools/call needs a name")
        val arguments = params["arguments"] as? JsonObject ?: JsonObject(emptyMap())
        val result = tools.call(name, arguments)
        return buildJsonObject {
            put(
                "content",
                buildJsonArray {
                    for (item in result.content) {
                        add(
                            when (item) {
                                is Content.Text -> buildJsonObject {
                                    put("type", "text")
                                    put("text", item.text)
                                }
                                is Content.Image -> buildJsonObject {
                                    put("type", "image")
                                    put("data", Base64.getEncoder().encodeToString(item.png))
                                    put("mimeType", "image/png")
                                }
                            },
                        )
                    }
                },
            )
            put("isError", result.isError)
        }
    }

    private fun describe(tool: Tool) = buildJsonObject {
        put("name", tool.name)
        put("title", tool.title)
        put("description", tool.description)
        put("inputSchema", tool.schema)
        putJsonObject("annotations") {
            put("title", tool.title)
            put("readOnlyHint", tool.readOnly)
            put("destructiveHint", tool.destructive)
            put("idempotentHint", tool.readOnly)
            put("openWorldHint", false)
        }
    }

    private fun success(id: JsonElement, result: JsonObject) = buildJsonObject {
        put("jsonrpc", "2.0")
        put("id", id)
        put("result", result)
    }

    private fun failure(id: JsonElement, code: Int, message: String) = buildJsonObject {
        put("jsonrpc", "2.0")
        put("id", id)
        putJsonObject("error") {
            put("code", code)
            put("message", message)
        }
    }

    companion object {
        const val VERSION = "0.1.0"

        /** Protocol versions this server speaks, newest first. */
        val VERSIONS = listOf("2025-11-25", "2025-06-18", "2025-03-26", "2024-11-05")

        private const val PARSE_ERROR = -32700
        private const val INVALID_REQUEST = -32600
        private const val METHOD_NOT_FOUND = -32601
        private const val INTERNAL_ERROR = -32603

        val INSTRUCTIONS = """
            These tools reach the user's handwritten notebooks from Bansho, a notes app on their tablet, through a
            folder the app keeps a copy of the library in.

            To answer questions about the notes, find the notebook (list_notebooks, search_notes), get its outline
            (read_notebook), then look at the pages that matter with view_page: handwriting is only readable by
            looking. Quote what the user wrote faithfully and say which page it is on.

            To write or draw, use draw on a page, placing things by the rulers view_page shows (page points from the
            top-left corner). Prefer clear diagrams: boxes with labels, arrows between them, short words. What you
            add can be erased by the user like their own ink. Your changes reach the tablet when the folder syncs
            and Bansho is open; they are not instant.

            Do not erase or move the user's own writing unless they ask you to.
        """.trimIndent()
    }
}
