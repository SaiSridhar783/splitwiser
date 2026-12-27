package com.splitwiseclone.platform

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Where today's exchange rates come from: free, updated once a day, and in return for a link. */
const val RATES_BY = "Exchange Rate API"
const val RATES_BY_URL = "https://www.exchangerate-api.com"

private const val TIMEOUT_MS = 15_000

/** Units of each currency for one US dollar. */
suspend fun todaysRates(): Result<Map<String, Double>> = withContext(Dispatchers.IO) {
    runCatching {
        val connection = URL("https://open.er-api.com/v6/latest/USD").openConnection() as HttpURLConnection
        connection.connectTimeout = TIMEOUT_MS
        connection.readTimeout = TIMEOUT_MS
        val reply = try {
            Json.parseToJsonElement(connection.inputStream.bufferedReader().readText()).jsonObject
        } finally {
            connection.disconnect()
        }
        check(reply["result"]?.jsonPrimitive?.content == "success")
        reply.getValue("rates").jsonObject.mapValues { it.value.jsonPrimitive.double }
    }.recoverCatching { throw IOException("Could not get today's rates. Check your internet and try again.", it) }
}
