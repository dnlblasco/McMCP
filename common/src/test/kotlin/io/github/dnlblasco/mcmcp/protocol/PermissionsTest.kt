package io.github.dnlblasco.mcmcp.protocol

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PermissionsTest {
    @Test
    fun `everything is allowed by default`() {
        Category.entries.flatMap { it.tools }.forEach { assertNull(Permissions().denial(it), it) }
    }

    @Test
    fun `read-only leaves only observation`() {
        val readOnly = Permissions(Category.entries.map { it.id }.toSet())
        Category.entries.forEach { category ->
            category.tools.forEach {
                if (category == Category.OBSERVE) assertNull(readOnly.denial(it), it) else assertNotNull(readOnly.denial(it), it)
            }
        }
    }

    @Test
    fun `a single tool can be disabled`() {
        val permissions = Permissions(disabledTools = setOf("goto"))
        assertTrue("'goto'" in permissions.denial("goto")!!)
        assertNull(permissions.denial("move"))
    }

    @Test
    fun `release_all cannot be disabled`() {
        assertNull(Permissions(disabledTools = setOf("release_all")).denial("release_all"))
    }

    @Test
    fun `unclassified tools are denied`() {
        assertNotNull(Permissions().denial("something_new"))
    }

    @Test
    fun `no tool is in two categories`() {
        val all = Category.entries.flatMap { it.tools }
        assertEquals(all.size, all.toSet().size)
    }
}
