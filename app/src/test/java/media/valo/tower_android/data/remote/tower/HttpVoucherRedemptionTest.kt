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

package media.valo.tower_android.data.remote.tower

import com.sun.net.httpserver.HttpServer
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.MockRequestHandler
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.plugins.ClientRequestException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.ServerResponseException
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.JsonConvertException
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import media.valo.tower_android.FakeSettingsDataSource
import media.valo.tower_android.data.local.preferences.credentials.CredentialDataSource
import media.valo.tower_android.data.local.preferences.credentials.CredentialRepository
import media.valo.tower_android.data.local.preferences.settings.SettingsRepository
import media.valo.tower_android.model.RedeemedVoucher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

private const val USER_ID = "75f9dc5d-06ae-4b36-9d78-3d8bd6086a12"
private const val CODE = "ABCD-2345"
private const val API_ENDPOINT = "https://voucher-contract.invalid:8443"
private const val SUCCESS_RESPONSE =
    """{"name":"Willkommensgutschein","minutes":60,"validUntil":"2027-12-01T12:15:16.123Z"}"""

/** Exercises redemption's HTTP contract with an in-memory engine and a loopback retry check. */
@OptIn(ExperimentalTime::class)
class HttpVoucherRedemptionTest {

    /** Sends exactly the configured endpoint, credential identity, and voucher payload. */
    @Test
    fun `posts JSON voucher and stored identity to the configured endpoint`() = runBlocking {
        withDataSource { dataSource, engine ->
            val voucher = dataSource.redeemVoucher(CODE)

            val request = engine.requestHistory.single()
            assertEquals(HttpMethod.Post, request.method)
            assertEquals("$API_ENDPOINT/redeemVoucher", request.url.toString())
            assertEquals("/redeemVoucher", request.url.encodedPath)
            assertEquals(
                ContentType.Application.Json,
                request.body.contentType
            )
            assertEquals(
                JsonObject(mapOf("userId" to JsonPrimitive(USER_ID), "code" to JsonPrimitive(CODE))),
                Json.parseToJsonElement(request.body.toByteArray().decodeToString())
            )
            assertEquals(
                RedeemedVoucher(
                    name = "Willkommensgutschein",
                    minutes = 60,
                    validUntil = Instant.parse("2027-12-01T12:15:16.123Z")
                ),
                voucher
            )
        }
    }

    /** Preserves a configured base path rather than falling back to the production endpoint. */
    @Test
    fun `uses an alternate settings endpoint with a base path`() = runBlocking {
        withDataSource(apiEndpoint = "https://alternate-contract.invalid:9443/tower") { dataSource, engine ->
            dataSource.redeemVoucher(CODE)

            assertEquals(
                "https://alternate-contract.invalid:9443/tower/redeemVoucher",
                engine.requestHistory.single().url.toString()
            )
        }
    }

    /** Decodes ISO-8601 offsets and ignores additional response fields like production. */
    @Test
    fun `decodes receipt with extra fields and an ISO timestamp offset`() = runBlocking {
        withDataSource(handler = {
            respondJson(
                """{
                    "name":"Zusätzliche Minuten",
                    "minutes":9007199254740991,
                    "validUntil":"2027-12-01T14:15:16.123+02:00",
                    "futureField":{"enabled":true},
                    "otherField":[1,2,3]
                }""".trimIndent()
            )
        }) { dataSource, engine ->
            assertEquals(
                RedeemedVoucher(
                    name = "Zusätzliche Minuten",
                    minutes = 9007199254740991L,
                    validUntil = Instant.parse("2027-12-01T12:15:16.123Z")
                ),
                dataSource.redeemVoucher(CODE)
            )
            assertEquals(1, engine.requestHistory.size)
        }
    }

    /** Rejects absent credentials before the HTTP engine is invoked. */
    @Test
    fun `missing identity sends no request`() = runBlocking {
        assertMissingIdentity(null)
    }

    /** Rejects empty and whitespace-only credentials before the HTTP engine is invoked. */
    @Test
    fun `blank identities send no request`() = runBlocking {
        for (userId in listOf("", " ", "\t\r\n")) {
            assertMissingIdentity(userId)
        }
    }

    /** Maps a backend syntax rejection to the public invalid-request reason without retrying. */
    @Test
    fun `400 maps to invalid request without retry`() = runBlocking {
        assertRejection(HttpStatusCode.BadRequest, VoucherRedemptionException.Reason.INVALID_REQUEST)
    }

    /** Maps an unavailable voucher to the public not-redeemable reason without retrying. */
    @Test
    fun `404 maps to not redeemable without retry`() = runBlocking {
        assertRejection(HttpStatusCode.NotFound, VoucherRedemptionException.Reason.NOT_REDEEMABLE)
    }

    /** Leaves server failures unconfirmed and never repeats the redemption request. */
    @Test
    fun `500 propagates without retry`() = runBlocking {
        withDataSource(handler = {
            respondJson("""{"error":"internal server error"}""", HttpStatusCode.InternalServerError)
        }) { dataSource, engine ->
            val error = assertFailure<ServerResponseException> { dataSource.redeemVoucher(CODE) }

            assertEquals(HttpStatusCode.InternalServerError, error.response.status)
            assertEquals(1, engine.requestHistory.size)
        }
    }

    /** Leaves transport failures unconfirmed and counts even failed engine invocations. */
    @Test
    fun `network failure propagates without retry`() = runBlocking {
        val attempts = AtomicInteger()
        withDataSource(handler = {
            attempts.incrementAndGet()
            throw IOException("Simulated connection failure")
        }) { dataSource, _ ->
            assertFailure<IOException> { dataSource.redeemVoucher(CODE) }

            assertEquals(1, attempts.get())
        }
    }

    /** Rejects a malformed successful response without replaying a potentially consumed voucher. */
    @Test
    fun `invalid JSON fails without retry`() = runBlocking {
        withDataSource(handler = { respondJson("not valid JSON") }) { dataSource, engine ->
            assertFailure<JsonConvertException> { dataSource.redeemVoucher(CODE) }

            assertEquals(1, engine.requestHistory.size)
        }
    }

    /** The real production engine must not replay redemption after an HTTP 408 response. */
    @Test
    fun `OkHttp does not automatically retry a consumed voucher request`() = runBlocking {
        val attempts = AtomicInteger()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/redeemVoucher") { exchange ->
            exchange.use {
                exchange.requestBody.readBytes()
                val status = if (attempts.incrementAndGet() == 1) 408 else 200
                val response = if (status == 408) "{}" else SUCCESS_RESPONSE
                val bytes = response.toByteArray()
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(status, bytes.size.toLong())
                exchange.responseBody.write(bytes)
            }
        }
        val client = HttpClient(OkHttp) {
            expectSuccess = true
            install(ContentNegotiation) { json() }
            install(HttpTimeout) { requestTimeoutMillis = 5_000 }
        }
        try {
            server.start()
            val settings = SettingsRepository(FakeSettingsDataSource()).apply {
                setApiEndpoint("http://127.0.0.1:${server.address.port}")
            }
            val credentials = CredentialRepository(object : CredentialDataSource {
                override val userIdFlow = flowOf(USER_ID)
                override suspend fun setUserId(userId: String?) = Unit
            })
            val source = HttpTowerDataSource(client, settings, credentials)
            val error = assertFailure<ClientRequestException> { source.redeemVoucher(CODE) }

            assertEquals(HttpStatusCode.RequestTimeout, error.response.status)
            assertEquals(1, attempts.get())
        } finally {
            client.close()
            server.stop(0)
        }
    }

    private suspend fun assertMissingIdentity(userId: String?) {
        val attempts = AtomicInteger()
        withDataSource(userId = userId, handler = {
            attempts.incrementAndGet()
            respondJson()
        }) { dataSource, engine ->
            val error = assertFailure<VoucherRedemptionException> { dataSource.redeemVoucher(CODE) }

            assertEquals(VoucherRedemptionException.Reason.MISSING_USER, error.reason)
            assertEquals(0, attempts.get())
            assertTrue(engine.requestHistory.isEmpty())
        }
    }

    private suspend fun assertRejection(
        status: HttpStatusCode,
        reason: VoucherRedemptionException.Reason
    ) {
        withDataSource(handler = {
            respondJson("""{"error":"redemption rejected"}""", status)
        }) { dataSource, engine ->
            val error = assertFailure<VoucherRedemptionException> { dataSource.redeemVoucher(CODE) }

            assertEquals(reason, error.reason)
            assertEquals(1, engine.requestHistory.size)
        }
    }

    private suspend fun withDataSource(
        userId: String? = USER_ID,
        apiEndpoint: String = API_ENDPOINT,
        handler: MockRequestHandler = { respondJson() },
        block: suspend (HttpTowerDataSource, MockEngine) -> Unit
    ) {
        val settings = SettingsRepository(FakeSettingsDataSource()).apply {
            setApiEndpoint(apiEndpoint)
        }
        val credentials = CredentialRepository(object : CredentialDataSource {
            override val userIdFlow = flowOf(userId)

            override suspend fun setUserId(userId: String?) = Unit
        })
        val engine = MockEngine(handler)
        val client = HttpClient(engine) {
            expectSuccess = true
            install(ContentNegotiation) {
                json(Json { ignoreUnknownKeys = true })
            }
        }
        try {
            block(HttpTowerDataSource(client, settings, credentials), engine)
        } finally {
            client.close()
            engine.close()
        }
    }

    private fun MockRequestHandleScope.respondJson(
        content: String = SUCCESS_RESPONSE,
        status: HttpStatusCode = HttpStatusCode.OK
    ) = respond(content, status, headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()))

    private inline fun <reified T : Throwable> assertFailure(block: () -> Unit): T {
        val error = runCatching(block).exceptionOrNull()
        assertTrue("Expected ${T::class.java.simpleName}, got $error", error is T)
        return error as T
    }
}
