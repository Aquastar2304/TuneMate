package com.tunemate.app.core.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Every backend route (research/01: 77 routes) is listed once and has a typed function. */
class ApiCoverageTest {

    @Test fun allSeventySevenRoutesAreListedOnce() {
        assertEquals(77, Api.ENDPOINTS.size)
        assertEquals(Api.ENDPOINTS.size, Api.ENDPOINTS.toSet().size)
    }

    @Test fun everyListedRouteHasAFunctionDocumentingIt() {
        val source = listOf("src/main/java/com/tunemate/app/core/net/Api.kt", "app/src/main/java/com/tunemate/app/core/net/Api.kt")
            .map(::File).first { it.exists() }.readText()
        val documented = Regex("/\\*\\* (GET|POST|PUT|PATCH|DELETE) (/[^\\s?:]*)").findAll(source)
            .map { "${it.groupValues[1]} ${normalise(it.groupValues[2])}" }.toSet()
        Api.ENDPOINTS.forEach { endpoint ->
            val (method, path) = endpoint.split(" ")
            assertTrue("no function documents $endpoint", "$method ${normalise(path)}" in documented)
        }
    }

    /** Path parameters compare equal whatever their names. */
    private fun normalise(path: String) = path.replace(Regex("\\{[^}]+\\}"), "{}")
}
