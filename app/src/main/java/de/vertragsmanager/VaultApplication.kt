package de.vertragsmanager

import android.app.Application
import de.vertragsmanager.data.VaultRepository

class VaultApplication : Application() {
    val vault by lazy { VaultRepository(this) }
}
