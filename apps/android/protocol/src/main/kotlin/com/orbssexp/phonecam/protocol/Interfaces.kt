package com.orbssexp.phonecam.protocol

/** Publishes the phone on the network; `:app` implements it with NsdManager. */
interface Advertiser {
    fun start(name: String, port: Int, serviceId: String)
    fun stop()
}

/** Callbacks from [PeerServer]; they run on its reader threads, so keep them short. */
interface PeerEvents {
    fun onSet(set: Control.Set)
    fun onKeyframeRequested()
    fun onDesktopConnected(authenticated: Boolean)
}
