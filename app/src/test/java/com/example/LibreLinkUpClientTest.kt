package com.example

import com.example.libre.LibreLinkUpClient
import com.example.libre.LibreLinkUpSyncWorker
import com.example.libre.LluSyncResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibreLinkUpClientTest {

    @Test
    fun `resolves global and regional base urls accurately`() {
        assertEquals("https://api.libreview.io/", LibreLinkUpClient.baseUrlForRegion(""))
        assertEquals("https://api.libreview.io/", LibreLinkUpClient.baseUrlForRegion("AUTO"))
        assertEquals("https://api-eu.libreview.io/", LibreLinkUpClient.baseUrlForRegion("eu"))
        assertEquals("https://api-eu2.libreview.io/", LibreLinkUpClient.baseUrlForRegion("EU2"))
        assertEquals("https://api-us.libreview.io/", LibreLinkUpClient.baseUrlForRegion("US"))
    }

    @Test
    fun `computes lowercase 64-char sha256 Account-Id hash`() {
        val hash = LibreLinkUpClient.sha256Hex("abc")
        assertEquals(64, hash.length)
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", hash)
    }

    @Test
    fun `parses error bodies for status 920 minimumVersion and status 4`() {
        val v920 = LibreLinkUpClient.parseLoginErrorBody(
            """{"status":920,"data":{"minimumVersion":"4.18.0"}}"""
        )
        assertNotNull(v920)
        assertEquals(920, v920?.status)
        assertEquals("4.18.0", v920?.data?.minimumVersion)

        val v4 = LibreLinkUpClient.parseLoginErrorBody(
            """{"status":4,"data":{"authTicket":{"token":"abc","expires":1999999999}}}"""
        )
        assertNotNull(v4)
        assertEquals(4, v4?.status)
        assertEquals("abc", v4?.data?.authTicket?.token)
    }

    @Test
    fun `distinguishes ToU status 4 from invalid credentials status 2 and rate limit`() {
        val dummyApi = LibreLinkUpClient.create()

        val status4 = LibreLinkUpClient.parseLoginErrorBody("""{"status":4}""")
        val outcome4 = LibreLinkUpSyncWorker.interpretFinalLoginAttempt(
            LibreLinkUpSyncWorker.Companion.SingleLoginAttempt.Parsed(200, "OK", status4),
            "EU2",
            dummyApi
        )
        assertTrue(outcome4.toString().contains("TermsAcceptanceRequired"))

        val status2 = LibreLinkUpClient.parseLoginErrorBody("""{"status":2}""")
        val outcome2 = LibreLinkUpSyncWorker.interpretFinalLoginAttempt(
            LibreLinkUpSyncWorker.Companion.SingleLoginAttempt.Parsed(200, "OK", status2),
            "EU2",
            dummyApi
        )
        assertTrue(outcome2.toString().contains("InvalidCredentials"))

        val outcome429 = LibreLinkUpSyncWorker.interpretFinalLoginAttempt(
            LibreLinkUpSyncWorker.Companion.SingleLoginAttempt.Parsed(429, "Too Many Requests", null),
            "EU2",
            dummyApi
        )
        assertTrue(outcome429.toString().contains("RateLimited"))
    }

    @Test
    fun `produces clear italian message when connections are empty`() {
        val msg = LluSyncResult.NoConnectionsFound.toUserMessage()
        assertTrue(msg.contains("Accesso riuscito"))
        assertTrue(msg.contains("LibreLinkUp"))
    }
}
