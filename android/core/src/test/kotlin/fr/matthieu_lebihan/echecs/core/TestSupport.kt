package fr.matthieu_lebihan.echecs.core

import org.junit.Assert

/** Équivalent de `#expect(throws:)` : le bloc doit lever une exception de type `T`, qui est renvoyée. */
internal inline fun <reified T : Throwable> expectThrows(noinline block: () -> Unit): T =
    Assert.assertThrows(T::class.java) { block() }
