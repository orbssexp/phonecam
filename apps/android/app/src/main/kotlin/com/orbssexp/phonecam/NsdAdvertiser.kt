package com.orbssexp.phonecam

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.provider.Settings
import com.orbssexp.phonecam.protocol.Advertiser

/** Registers `_phonecam._tcp` through NsdManager so the desktop finds the phone on the LAN. */
class NsdAdvertiser(context: Context, private val log: (String) -> Unit) : Advertiser {
    private val app = context.applicationContext
    private val nsd = app.getSystemService(Context.NSD_SERVICE) as NsdManager
    private var listener: NsdManager.RegistrationListener? = null
    private var retried = false
    private var last: Triple<String, Int, String>? = null

    @Synchronized
    override fun start(name: String, port: Int, serviceId: String) {
        stop()
        retried = false
        last = Triple(name, port, serviceId)
        register(name, port, serviceId)
    }

    @Synchronized
    private fun register(name: String, port: Int, serviceId: String) {
        val label = name.ifBlank { "Android" }
        val info = NsdServiceInfo().apply {
            serviceName = label
            serviceType = "_phonecam._tcp"
            setPort(port)
            setAttribute("v", "1")
            setAttribute("name", label)
            setAttribute("id", serviceId)
        }
        val l = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(i: NsdServiceInfo) = log("nsd: registered as ${i.serviceName} on $port")
            override fun onRegistrationFailed(i: NsdServiceInfo, errorCode: Int) {
                log("nsd: registration failed code=$errorCode")
                retryOnce()
            }
            override fun onServiceUnregistered(i: NsdServiceInfo) = log("nsd: unregistered")
            override fun onUnregistrationFailed(i: NsdServiceInfo, errorCode: Int) =
                log("nsd: unregistration failed code=$errorCode")
        }
        listener = l
        try {
            nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, l)
        } catch (e: Exception) {
            log("nsd: register threw ${e.javaClass.simpleName}")
        }
    }

    @Synchronized
    private fun retryOnce() {
        if (retried) return
        retried = true
        val l = last ?: return
        log("nsd: retrying registration once")
        listener = null
        register(l.first, l.second, l.third)
    }

    @Synchronized
    override fun stop() {
        val l = listener ?: return
        listener = null
        try {
            nsd.unregisterService(l)
        } catch (e: Exception) {
            log("nsd: unregister threw ${e.javaClass.simpleName}")
        }
    }

    companion object {
        fun deviceName(context: Context): String {
            val n = try {
                Settings.Global.getString(context.contentResolver, "device_name")
            } catch (e: Exception) {
                null
            }
            return (n?.takeIf { it.isNotBlank() } ?: Build.MODEL?.takeIf { it.isNotBlank() }) ?: "Android"
        }
    }
}
