package com.medibrief.patient

import android.app.Application
import com.medibrief.patient.data.Repository
import com.medibrief.patient.data.SessionStore

/**
 * Creates the app's shared objects once (simple manual dependency injection).
 * Screens get the repository with `(context.applicationContext as MediBriefApp).repository`.
 */
class MediBriefApp : Application() {

    lateinit var repository: Repository
        private set

    override fun onCreate() {
        super.onCreate()
        repository = Repository(this, SessionStore(this))
    }
}
