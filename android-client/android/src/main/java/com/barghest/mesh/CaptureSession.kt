// Copyright (c) BARGHEST
// SPDX-License-Identifier: AGPL-3.0-or-later

package com.barghest.mesh

import android.content.Context
import android.os.ParcelFileDescriptor
import android.util.Log
import org.barghest.meshnet.meshnetmobile.LocalForwarder
import org.barghest.meshnet.meshnetmobile.Meshnetmobile
import java.io.File
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.Instant

// CaptureSession records the device's traffic to a pcap file without requiring a MESHnet connection
object CaptureSession {
    private const val TAG = "CaptureSession"
    private val fileTime = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HHmmss'Z'").withZone(
        ZoneOffset.UTC)

    class Result(val file: File, val error: String?)

    private class Running(val forwarder: LocalForwarder, val file: File)
    @Volatile private var running: Running? = null
    val isRunning: Boolean
        get() = running != null

    fun capturesDir(context: Context): File = File(context.filesDir, "captures").apply { mkdirs() }

    @Synchronized
    fun start(context: Context, vpn: ParcelFileDescriptor): File? {
        if (running != null) {
            vpn.close()
            return null
        }

        val out = File(capturesDir(context), "capture-${fileTime.format(Instant.now())}.pcap")
        return try {
            val capture = ParcelFileDescriptor.open(
                out,
                ParcelFileDescriptor.MODE_WRITE_ONLY or
                        ParcelFileDescriptor.MODE_CREATE or
                        ParcelFileDescriptor.MODE_TRUNCATE)
            // MESHnet owns both fds from here, and closes them on error too.
            val forwarder = Meshnetmobile.startLocalForwarding(vpn.detachFd().toLong(), capture.detachFd().toLong())
            running = Running(forwarder, out)
            Log.d(TAG, "capture started: ${out.name}")
            out
        } catch (e: Exception) {
            Log.e(TAG, "capture did not start: ${e.message}")
            vpn.close()
            null
        }
    }

    @Synchronized
    fun stop(): Result? {
        val r = running ?: return null
        running = null

        r.forwarder.stop()
        val err = r.forwarder.captureErr().ifEmpty { null }
        if (err != null) Log.e(TAG, "capture ended early: $err")
        Log.d(TAG, "capture stopped: ${r.file.name}")
        return Result(r.file, err)
    }
}