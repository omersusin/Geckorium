package com.omersusin.geckorium.pc

object Version {
    /** From gradle.properties, "dev" when the program runs from an IDE. */
    val NAME: String = Version::class.java.getResource("/geckorium/version.txt")?.readText()?.trim() ?: "dev"
}
