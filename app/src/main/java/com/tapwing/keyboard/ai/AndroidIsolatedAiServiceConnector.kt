// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ai

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.RemoteException

/**
 * Android [IsolatedAiServiceConnector] binding to the non-exported `:ai` service.
 */
internal class AndroidIsolatedAiServiceConnector(
    private val appContext: Context
) : IsolatedAiServiceConnector {

    private val lock = Any()
    private var connection: ServiceConnection? = null
    private var linkedBinder: IBinder? = null
    private var deathRecipient: IBinder.DeathRecipient? = null

    override fun bind(callbacks: IsolatedAiBinderCallbacks): Boolean {
        val serviceConnection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                if (service == null) {
                    callbacks.onNullBinding()
                    return
                }
                val recipient = IBinder.DeathRecipient {
                    callbacks.onBindingDied()
                }
                try {
                    service.linkToDeath(recipient, 0)
                    synchronized(lock) {
                        linkedBinder = service
                        deathRecipient = recipient
                    }
                } catch (_: RemoteException) {
                    callbacks.onBindingDied()
                    return
                }
                val iface = IAiInferenceService.Stub.asInterface(service)
                if (iface == null) {
                    callbacks.onNullBinding()
                } else {
                    callbacks.onConnected(iface)
                }
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                unlinkDeathRecipient()
                callbacks.onDisconnected()
            }

            override fun onBindingDied(name: ComponentName?) {
                unlinkDeathRecipient()
                callbacks.onBindingDied()
            }

            override fun onNullBinding(name: ComponentName?) {
                unlinkDeathRecipient()
                callbacks.onNullBinding()
            }
        }

        synchronized(lock) {
            connection = serviceConnection
        }
        val intent = Intent(appContext, IsolatedAiService::class.java)
        val bound = try {
            appContext.bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE)
        } catch (_: Throwable) {
            false
        }
        if (!bound) {
            synchronized(lock) {
                if (connection === serviceConnection) {
                    connection = null
                }
            }
        }
        return bound
    }

    override fun unbind() {
        unlinkDeathRecipient()
        val connToUnbind = synchronized(lock) {
            val current = connection
            connection = null
            current
        } ?: return
        try {
            appContext.unbindService(connToUnbind)
        } catch (_: Throwable) {
            // Service may already have been torn down by the OS.
        }
    }

    private fun unlinkDeathRecipient() {
        val (binder, recipient) = synchronized(lock) {
            val b = linkedBinder
            val r = deathRecipient
            linkedBinder = null
            deathRecipient = null
            b to r
        }
        if (binder != null && recipient != null) {
            try {
                binder.unlinkToDeath(recipient, 0)
            } catch (_: Throwable) {
                // Already dead/unlinked.
            }
        }
    }
}
