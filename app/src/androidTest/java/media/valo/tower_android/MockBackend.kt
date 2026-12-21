/*
 * Copyright (c) 2026 valo.media GmbH
 * All rights reserved.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */

package media.valo.tower_android

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.http.parseQueryString
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.Assert.assertTrue

/**
 * Script HTTP exchanges without sockets while exercising the real HTTP data sources.
 * Every request must match the next expectation, including its URL and any form fields.
 * Mismatches are retained because startup and signup catch transport exceptions.
 */
class MockBackend {
    private val expected = ConcurrentLinkedQueue<Exchange>()
    private val failures = CopyOnWriteArrayList<String>()

    /** Create an offline-only engine; unexpected requests cannot reach the network. */
    fun engine(): MockEngine = MockEngine { request ->
        val exchange = expected.poll()
        val actual = "${request.method.value} ${request.url}"
        val expectedRequest = exchange?.let { "${it.method.value} ${it.url}" }
        val matchesRequest = actual == expectedRequest
        val matchesForm = exchange?.form?.let { form ->
            runCatching {
                val actualForm = parseQueryString(request.body.toByteArray().decodeToString())
                    .entries().associate { (key, values) -> key to values }
                actualForm == form.mapValues { (_, value) -> listOf(value) }
            }.getOrDefault(false)
        } ?: true
        if (!matchesRequest || !matchesForm) {
            failures += "Expected $expectedRequest with form ${exchange?.form}, got $actual (form matches: $matchesForm)"
            respond("Unexpected mock request", HttpStatusCode.InternalServerError)
        } else {
            respond(
                content = checkNotNull(exchange).response,
                status = exchange.status,
                headers = headersOf(HttpHeaders.ContentType, "application/json")
            )
        }
    }

    /** Queue a raw index response with a deterministic schedule and numeric API version. */
    fun enqueueIndex(
        serviceStatus: String = "open",
        apiVersion: String = BuildConfig.VERSION_NAME,
        status: HttpStatusCode = HttpStatusCode.OK
    ) {
        expected += Exchange(
            method = HttpMethod.Get,
            url = "$ENDPOINT/",
            response = """{"message":"success","apiVersion":"$apiVersion","openingHours":{"status":"$serviceStatus","description":"$SCHEDULE"}}""",
            status = status
        )
    }

    /** Queue the identity assigned to a fresh install by the registration endpoint. */
    fun enqueueRegistration() {
        expected += Exchange(HttpMethod.Post, "$ENDPOINT/registerUser", """{"userId":"$USER_ID"}""")
    }

    /** Expect signup without newsletter consent, including the submitted form values. */
    fun enqueueContactSignup() {
        expected += Exchange(
            method = HttpMethod.Post,
            url = CONTACTS_URL,
            response = "{}",
            form = mapOf("VORNAME" to "Theo", "NACHNAME" to "Test", "EMAIL" to "theo@example.invalid")
        )
    }

    /** Fail for swallowed HTTP mismatches or requests the UI never made. */
    fun assertComplete() {
        assertTrue("Unexpected HTTP exchanges: $failures", failures.isEmpty())
        assertTrue("Missing HTTP exchanges: ${expected.map { "${it.method.value} ${it.url}" }}", expected.isEmpty())
    }

    private data class Exchange(
        val method: HttpMethod,
        val url: String,
        val response: String,
        val status: HttpStatusCode = HttpStatusCode.OK,
        val form: Map<String, String>? = null
    )

    /** Fixed synthetic data shared by the HTTP fixtures and UI assertions. */
    companion object {
        /** Reserved hostname, never resolved because both clients use mock engines. */
        const val ENDPOINT = "https://tower.example.invalid"
        /** Registration response used in persistence and drawer assertions. */
        const val USER_ID = "instrumented-user-001"
        /** Schedule displayed verbatim by the closed-service screen. */
        const val SCHEDULE = "Montag bis Freitag, 09–17 Uhr"
        private const val CONTACTS_URL = "https://102627ed.sibforms.com/serve/MUIFABpOIcdIknGqDtcamMRgjIcj9BJT-Ewr9joLZM1SmpFL9Dm7o-AnSF0gekc1XtqqeMbvpWNTq_CdMr1bvKFSIzfpJeinXT0F30qsq-yBrmM3SxSCqPUW4IWdXCPoD-j6U7WjoYqx8M8y-1Kjah_hHDta4lVCNY1y5iD3TZxyL98_vyyXPeCO_2qykfkoeGTW2DzcUTMCZ6uV"
    }
}
