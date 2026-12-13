package org.gzook.ohanyan.ui

private val Spaces = Regex("""\s+""")

/** A subject title as the portal sends it ("Մաթեմատիկա VI"), with stray whitespace collapsed. */
fun subject(title: String): String = title.trim().replace(Spaces, " ")
