package com.omersusin.geckorium

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.database.sqlite.SQLiteDatabase
import com.omersusin.geckorium.core.LauncherIcon
import com.omersusin.geckorium.core.LauncherIconAction
import com.omersusin.geckorium.core.LauncherIconPlanner
import com.omersusin.geckorium.core.storage.AppDatabase

/**
 * Owns the four stable launcher activity aliases.
 *
 * Rules:
 * - Enable the target alias before disabling the previous one.
 * - Exactly one alias is enabled after a successful switch or reconciliation.
 * - Never kill the process (DONT_KILL_APP) so an active transfer is not aborted.
 * - Persist the desired id and reconciliation state in SQLite meta.
 * - Reconcile on startup; invalid persisted ids fall back to the approved default.
 */
object LauncherIconManager {

    data class ApplyResult(
        val success: Boolean,
        val fullyReconciled: Boolean,
        val icon: LauncherIcon
    )

    private data class ExecutionResult(
        val targetEnabled: Boolean,
        val allCommandsOk: Boolean
    )

    fun currentIcon(context: Context): LauncherIcon = try {
        val db = AppDatabase.getInstance(context.applicationContext).readableDatabase
        LauncherIcon.normalize(readMeta(db, AppDatabase.META_LAUNCHER_ICON_ID))
    } catch (_: Exception) {
        LauncherIcon.DEFAULT
    }

    /**
     * Applies the target icon now. Returns success only when the target alias is
     * enabled and the choice was persisted. If one or more disable commands fail
     * after the target is enabled, success is true with fullyReconciled false;
     * the next startup reconciliation retries the leftovers.
     */
    fun select(context: Context, icon: LauncherIcon): ApplyResult {
        val app = context.applicationContext
        return try {
            val db = AppDatabase.getInstance(app)
            val previous = LauncherIcon.normalize(
                readMeta(db.readableDatabase, AppDatabase.META_LAUNCHER_ICON_ID)
            )
            val before = readAliasStates(app)
            val plan = LauncherIconPlanner.plan(before, icon)
            if (plan.isEmpty()) {
                val saved = writeMeta(db, icon, LauncherIconPlanner.isReconciled(before, icon))
                return ApplyResult(saved, saved, icon)
            }
            val execution = execute(app, plan, icon)
            if (!execution.targetEnabled) {
                return ApplyResult(false, false, previous)
            }
            val after = readAliasStates(app)
            val reconciled = execution.allCommandsOk &&
                LauncherIconPlanner.isReconciled(after, icon)
            val saved = writeMeta(db, icon, reconciled)
            if (!saved) {
                // Best effort restore of the previous alias if persistence failed.
                val restore = LauncherIconPlanner.plan(readAliasStates(app), previous)
                if (restore.isNotEmpty()) execute(app, restore, previous)
                return ApplyResult(false, false, previous)
            }
            ApplyResult(true, reconciled, icon)
        } catch (_: Exception) {
            ApplyResult(false, false, currentIcon(app))
        }
    }

    fun resetToDefault(context: Context): ApplyResult = select(context, LauncherIcon.DEFAULT)

    /**
     * Called from MainActivity.onCreate. Repairs missing/multiple aliases after
     * crash, update, OEM launcher refresh or a prior failed disable command.
     */
    fun reconcile(context: Context): ApplyResult {
        val app = context.applicationContext
        return try {
            val db = AppDatabase.getInstance(app)
            val storedRaw = readMeta(db.readableDatabase, AppDatabase.META_LAUNCHER_ICON_ID)
            val desired = LauncherIcon.normalize(storedRaw)
            val before = readAliasStates(app)
            val plan = LauncherIconPlanner.plan(before, desired)
            if (plan.isEmpty()) {
                val saved = writeMeta(
                    db,
                    desired,
                    LauncherIconPlanner.isReconciled(before, desired)
                )
                return ApplyResult(saved, saved, desired)
            }
            val execution = execute(app, plan, desired)
            if (!execution.targetEnabled) {
                // Recovery: if a non-default alias cannot be enabled, fall back to default.
                if (desired != LauncherIcon.DEFAULT) {
                    val fallbackPlan = LauncherIconPlanner.plan(
                        readAliasStates(app),
                        LauncherIcon.DEFAULT
                    )
                    val fallback = if (fallbackPlan.isEmpty()) {
                        ExecutionResult(true, true)
                    } else {
                        execute(app, fallbackPlan, LauncherIcon.DEFAULT)
                    }
                    if (fallback.targetEnabled) {
                        val afterFallback = readAliasStates(app)
                        val reconciled = fallback.allCommandsOk &&
                            LauncherIconPlanner.isReconciled(afterFallback, LauncherIcon.DEFAULT)
                        val saved = writeMeta(db, LauncherIcon.DEFAULT, reconciled)
                        return ApplyResult(saved, reconciled, LauncherIcon.DEFAULT)
                    }
                }
                return ApplyResult(false, false, desired)
            }
            val after = readAliasStates(app)
            val reconciled = execution.allCommandsOk &&
                LauncherIconPlanner.isReconciled(after, desired)
            val saved = writeMeta(db, desired, reconciled)
            ApplyResult(saved, reconciled, desired)
        } catch (_: Exception) {
            ApplyResult(false, false, currentIcon(app))
        }
    }

    private fun execute(
        context: Context,
        plan: List<LauncherIconAction>,
        desired: LauncherIcon
    ): ExecutionResult {
        var disableFailed = false
        for (action in plan) {
            val ok = setAliasEnabled(context, action.icon, action.enabled)
            if (action.enabled && action.icon == desired && !ok) {
                // Desired enable failed before any disable command ran.
                return ExecutionResult(false, false)
            }
            if (!action.enabled && !ok) disableFailed = true
        }
        val targetEnabled = isAliasEnabled(context, desired)
        return ExecutionResult(targetEnabled, !disableFailed)
    }

    private fun readAliasStates(context: Context): Map<LauncherIcon, Boolean> =
        LauncherIcon.values().associateWith { isAliasEnabled(context, it) }

    private fun isAliasEnabled(context: Context, icon: LauncherIcon): Boolean {
        val pm = context.packageManager
        val component = ComponentName(context.packageName, icon.aliasComponent)
        return try {
            when (pm.getComponentEnabledSetting(component)) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER,
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED -> false
                else -> icon == LauncherIcon.DEFAULT
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun setAliasEnabled(context: Context, icon: LauncherIcon, enabled: Boolean): Boolean {
        val component = ComponentName(context.packageName, icon.aliasComponent)
        return try {
            context.packageManager.setComponentEnabledSetting(
                component,
                if (enabled) {
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                } else {
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                },
                PackageManager.DONT_KILL_APP
            )
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun writeMeta(db: AppDatabase, icon: LauncherIcon, reconciled: Boolean): Boolean =
        try {
            val writable = db.writableDatabase
            writable.beginTransaction()
            try {
                putMeta(writable, AppDatabase.META_LAUNCHER_ICON_ID, icon.id)
                putMeta(
                    writable,
                    AppDatabase.META_LAUNCHER_ICON_RECONCILED,
                    if (reconciled) "1" else "0"
                )
                writable.setTransactionSuccessful()
            } finally {
                writable.endTransaction()
            }
            true
        } catch (_: Exception) {
            false
        }

    private fun readMeta(db: SQLiteDatabase, key: String): String? =
        db.rawQuery(
            "SELECT ${AppDatabase.COL_META_VALUE} FROM ${AppDatabase.TABLE_META} " +
                "WHERE ${AppDatabase.COL_META_KEY} = ?",
            arrayOf(key)
        ).use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }

    private fun putMeta(db: SQLiteDatabase, key: String, value: String) {
        db.execSQL(
            "INSERT OR REPLACE INTO ${AppDatabase.TABLE_META} " +
                "(${AppDatabase.COL_META_KEY}, ${AppDatabase.COL_META_VALUE}) VALUES (?, ?)",
            arrayOf(key, value)
        )
    }
}
