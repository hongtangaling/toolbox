package com.al.jmsearcher.tools.entertainment.casino

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import java.io.IOException

private val Context.casinoLedgerDataStore: DataStore<Preferences> by
    preferencesDataStore(name = "casino_ledger")

/**
 * 娱乐场流水存档。
 *
 * 与农场存档分开存，避免每次记一局都要重写整份农场状态（作物生长进度也在里面）。
 */
internal class CasinoLedgerStore(context: Context) {

    private val dataStore = context.applicationContext.casinoLedgerDataStore

    suspend fun load(): List<LedgerEntry> = decodeLedger(
        dataStore.data
            .catch { error ->
                if (error is IOException) emit(emptyPreferences()) else throw error
            }
            .first()[ledgerKey],
    )

    suspend fun save(entries: List<LedgerEntry>) {
        dataStore.edit { preferences ->
            preferences[ledgerKey] = encodeLedger(entries.takeLast(LEDGER_CAPACITY))
        }
    }

    private companion object {
        val ledgerKey = stringPreferencesKey("ledger_json")
    }
}
