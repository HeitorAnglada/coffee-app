package com.heitoranglada.coffeeapp

import android.app.Application
import com.heitoranglada.coffeeapp.brewing.AlertSettingsStore
import com.heitoranglada.coffeeapp.brewing.BrewController
import com.heitoranglada.coffeeapp.data.CalculatorStore
import com.heitoranglada.coffeeapp.data.CoffeeDatabase
import com.heitoranglada.coffeeapp.data.CoffeeRepository
import com.heitoranglada.coffeeapp.data.backup.BackupManager
import com.heitoranglada.coffeeapp.data.journal.JournalDatabase
import com.heitoranglada.coffeeapp.data.journal.JournalRepository
import com.heitoranglada.coffeeapp.data.journal.PhotoStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class CoffeeApplication : Application() {
    private val coffeeDb by lazy { CoffeeDatabase.create(this) }
    private val journalDb by lazy { JournalDatabase.create(this) }

    val repository: CoffeeRepository by lazy {
        CoffeeRepository(coffeeDb).also { repo ->
            // Os grãos do diário também aparecem como sugestão no campo "café".
            repo.extraCoffees = journal.observeBeanNames()
        }
    }

    val journal: JournalRepository by lazy { JournalRepository(journalDb, PhotoStore(this)) }

    val calculator: CalculatorStore by lazy { CalculatorStore(this) }

    val alerts: AlertSettingsStore by lazy { AlertSettingsStore(this) }

    /** Preparo em andamento, com os avisos e a notificação. */
    val brewing: BrewController by lazy { BrewController(this, alerts, mainScope) }

    val backup: BackupManager by lazy { BackupManager(this, coffeeDb, journalDb, journal.photos) }

    private val mainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        brewing.start()
        appScope.launch { repository.seedIfFirstRun(this@CoffeeApplication) }
    }
}
