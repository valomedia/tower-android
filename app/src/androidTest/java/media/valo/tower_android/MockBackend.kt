/******************************************************************************
 * Copyright (c) 2026 valo.media GmbH                                         *
 * All rights reserved.                                                       *
 *                                                                            *
 * This program is free software: you can redistribute it and/or modify       *
 * it under the terms of the GNU Affero General Public License as             *
 * published by the Free Software Foundation, either version 3 of the         *
 * License, or (at your option) any later version.                            *
 *                                                                            *
 * This program is distributed in the hope that it will be useful,            *
 * but WITHOUT ANY WARRANTY; without even the implied warranty of             *
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the              *
 * GNU Affero General Public License for more details.                        *
 *                                                                            *
 * You should have received a copy of the GNU Affero General Public License   *
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.     *
 ******************************************************************************/

package media.valo.tower_android

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.http.parseUrlEncodedParameters
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.Job
import kotlinx.serialization.json.Json
import org.junit.Assert.assertTrue

/**
 * A strict, ordered HTTP script shared by the Tower and newsletter mock transports.
 * Raw JSON and form bodies still pass through the production data sources and serializers.
 * Unexpected requests are recorded even when the app catches their HTTP failures.
 * Neither client has a socket transport or any live-network fallback.
 */
class MockBackend {
    private data class Exchange(
        val method: HttpMethod,
        val url: String,
        val response: String,
        val status: HttpStatusCode = HttpStatusCode.OK,
        val form: Map<String, String>? = null
    )

    private val lock = Any()
    private val pending = ArrayDeque<Exchange>()
    private val errors = mutableListOf<String>()
    private val engine = MockEngine { request ->
        val body = request.body.toByteArray().decodeToString()
        val exchange = synchronized(lock) {
            val expected = pending.removeFirstOrNull()
            val problem = when {
                expected == null -> "Unexpected ${request.method.value} ${request.url}"
                request.method != expected.method || request.url.toString() != expected.url ->
                    "Expected ${expected.method.value} ${expected.url}, got ${request.method.value} ${request.url}"
                expected.form != null -> {
                    val form = body.parseUrlEncodedParameters().entries()
                        .associate { (key, values) -> key to values.singleOrNull() }
                    when {
                        request.body.contentType?.withoutParameters() != ContentType.Application.FormUrlEncoded ->
                            "Expected a form content type for ${request.url}"
                        form != expected.form -> "Unexpected contact form: $form"
                        else -> null
                    }
                }
                body.isNotEmpty() -> "Expected an empty request body for ${request.url}"
                else -> null
            }
            if (problem != null) {
                errors += problem
                null
            } else {
                expected
            }
        }
        respond(
            content = exchange?.response ?: """{"message":"unexpected mock request"}""",
            status = exchange?.status ?: HttpStatusCode.InternalServerError,
            headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
        )
    }

    /** Tower transport with the same success checking and JSON settings as the production client. */
    val towerClient = HttpClient(engine) {
        expectSuccess = true
        install(ContentNegotiation) {
            json(Json { ignoreUnknownKeys = true })
        }
    }

    /** Newsletter transport capturing even contacts-only signup without leaving the process. */
    val newsletterClient = HttpClient(engine)

    /** Enqueues one index response; a newer API major version exercises the mandatory-update gate. */
    fun expectIndex(
        open: Boolean = true,
        apiVersion: String = BuildConfig.VERSION_NAME,
        status: HttpStatusCode = HttpStatusCode.OK
    ) = enqueue(
        Exchange(
            method = HttpMethod.Get,
            url = "$API_ENDPOINT/",
            response = """{
                "message":"success",
                "apiVersion":"$apiVersion",
                "openingHours":{
                    "status":"${if (open) "open" else "closed"}",
                    "description":"$SCHEDULE"
                }
            }""".trimIndent(),
            status = status
        )
    )

    /** Enqueues registration of the fixed, synthetic backend identity. */
    fun expectRegistration() = enqueue(
        Exchange(HttpMethod.Post, "$API_ENDPOINT/registerUser", """{"userId":"$USER_ID"}""")
    )

    /** Requires a contacts-only form submission with exactly the supplied, decoded fields. */
    fun expectContact(firstName: String, lastName: String, email: String) = enqueue(
        Exchange(
            method = HttpMethod.Post,
            url = CONTACTS_URL,
            response = "",
            form = mapOf("VORNAME" to firstName, "NACHNAME" to lastName, "EMAIL" to email)
        )
    )

    /** Fails for missing, additional, reordered, or malformed requests, including swallowed errors. */
    fun assertComplete() = synchronized(lock) {
        assertTrue("Unexpected backend traffic: $errors", errors.isEmpty())
        assertTrue(
            "Missing backend requests: ${pending.map { "${it.method.value} ${it.url}" }}",
            pending.isEmpty()
        )
    }

    /** Closes both clients and their shared engine before a test's stores are removed. */
    suspend fun close() {
        towerClient.close()
        newsletterClient.close()
        engine.close()
        towerClient.coroutineContext[Job]?.join()
        newsletterClient.coroutineContext[Job]?.join()
        engine.coroutineContext[Job]?.join()
    }

    private fun enqueue(exchange: Exchange) = synchronized(lock) {
        pending.addLast(exchange)
    }

    /** Synthetic fixture values used by both the HTTP script and UI assertions. */
    companion object {
        /** Reserved domain, also stored in the test's real settings repository. */
        const val API_ENDPOINT = "https://tower.instrumented.invalid"

        /** Backend identity displayed by the drawer and retained across activity launches. */
        const val USER_ID = "00000000-0000-0000-0000-000000000218"

        /** Opening-hours copy whose appearance proves the response reached the UI. */
        const val SCHEDULE = "Montag bis Freitag von 9 bis 17 Uhr."

        private const val CONTACTS_URL = "https://102627ed.sibforms.com/serve/MUIFABpOIcdIknGqDtcamMRgjIcj9BJT-Ewr9joLZM1SmpFL9Dm7o-AnSF0gekc1XtqqeMbvpWNTq_CdMr1bvKFSIzfpJeinXT0F30qsq-yBrmM3SxSCqPUW4IWdXCPoD-j6U7WjoYqx8M8y-1Kjah_hHDta4lVCNY1y5iD3TZxyL98_vyyXPeCO_2qykfkoeGTW2DzcUTMCZ6uV"
    }
}
