package com.madeleine.stamp

import android.content.Context
import com.madeleine.stamp.data.PackStore
import java.io.File

/**
 * Las pruebas corren dentro de la app instalada: si se ejecutan en el celular de verdad,
 * NO deben tocar los paquetes que ya existen. Esto anota qué había antes y al final
 * borra solo lo que la prueba creó.
 */
class TestPacks(private val ctx: Context) {
    private val root get() = File(ctx.filesDir, "packs")
    private var before: Set<String> = emptySet()

    fun start() {
        before = root.list()?.toSet() ?: emptySet()
    }

    fun cleanup() {
        root.listFiles()?.filter { it.name !in before }?.forEach { it.deleteRecursively() }
    }

    /** Paquetes creados durante la prueba. */
    fun created() = PackStore.loadAll(ctx).filter { it.id !in before }
}
