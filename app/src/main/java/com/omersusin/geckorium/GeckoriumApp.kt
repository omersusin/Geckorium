package com.omersusin.geckorium

import android.app.Application
import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import com.omersusin.geckorium.core.sql.AndroidSql
import com.omersusin.geckorium.core.sql.Sql
import com.omersusin.geckorium.core.storage.LegacyPrefsMigrator
import com.omersusin.geckorium.root.ShizukuShell

/**
 * Process entry point. It owns [graph], the one place where app-wide objects
 * live. Work that must survive an Activity (a transfer, a restore, a settings
 * write) belongs to the graph and never to a screen.
 */
class GeckoriumApp : Application() {

    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        Sql.driver = AndroidSql
        graph = AppGraph(this)
        // The theme has to be known before the first Activity inflates, or the
        // app flashes the wrong colours and recreates itself.
        AppCompatDelegate.setDefaultNightMode(
            LegacyPrefsMigrator.themeForStartup(
                getSharedPreferences(LegacyPrefsMigrator.LEGACY_PREFS_NAME, MODE_PRIVATE),
                graph.startupPrefs
            )
        )
        ShizukuShell.initialize(this)
        graph.warmUp()
    }
}

/** Shortcut used by Activities, Fragments, Services and Views. */
val Context.graph: AppGraph
    get() = (applicationContext as GeckoriumApp).graph
