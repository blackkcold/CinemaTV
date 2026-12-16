package dev.cinematv

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import dev.cinematv.data.library.CinemaLibraryDatabase
import dev.cinematv.data.library.LegacyLibraryImport
import dev.cinematv.data.library.LocalMediaLibrary
import org.junit.rules.ExternalResource

/** Gives opted-in TvTestActivity tests an empty, disposable Room database. */
class TvTestLibraryIsolationRule : ExternalResource() {
    private var database: CinemaLibraryDatabase? = null

    override fun before() {
        check(TvTestActivity.libraryFactoryForTest == null) { "A TV test library override is already active" }
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val isolated = Room.inMemoryDatabaseBuilder(context, CinemaLibraryDatabase::class.java).build()
        database = isolated
        TvTestActivity.libraryFactoryForTest = {
            LocalMediaLibrary(
                databaseProvider = { isolated },
                legacyProvider = { LegacyLibraryImport(emptyList(), emptyList(), emptyList()) }
            )
        }
    }

    override fun after() {
        TvTestActivity.libraryFactoryForTest = null
        database?.close()
        database = null
    }
}
