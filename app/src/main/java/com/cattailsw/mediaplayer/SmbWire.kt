package com.cattailsw.mediaplayer

import android.net.Network
import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.mserref.NtStatus
import com.hierynomus.mssmb2.SMBApiException
import com.hierynomus.protocol.commons.socket.ProxySocketFactory
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.share.DiskShare
import java.io.Closeable
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.TimeUnit

internal class SmbFailure(message: String, val detail: String? = null) : IOException(message)

internal fun smbFailure(error: Exception): SmbFailure {
    if (error is SmbFailure) return error
    (error.cause as? SmbFailure)?.let { return it }
    return SmbFailure(when ((error as? SMBApiException)?.status) {
        NtStatus.STATUS_LOGON_FAILURE -> "Sign-in failed. Check the username and password."
        NtStatus.STATUS_ACCESS_DENIED -> "Access denied. Check the account’s read permission."
        NtStatus.STATUS_BAD_NETWORK_NAME -> "Share not found. Check the shared folder name."
        NtStatus.STATUS_OBJECT_NAME_NOT_FOUND, NtStatus.STATUS_OBJECT_PATH_NOT_FOUND -> "Folder or file not found."
        else -> "Couldn’t open the share. Check the address, network and SMB 2 or 3 settings."
    }, Diagnostics.network(error))
}

internal fun privateSmbAddress(ip: InetAddress): Boolean {
    val bytes = ip.address
    return if (bytes.size == 4) ip.isSiteLocalAddress else (bytes[0].toInt() and 0xfe) == 0xfc
}

// One login, one pinned LAN address. Never put these credentials in a Uri or saved state.
internal class SmbAccess(val network: Network, val root: SmbLocation, private val user: String?,
                         private val password: CharArray) : Closeable {
    private val connections = mutableSetOf<SmbLink>()
    private var revoked = false
    val guest get() = user == null
    val address by lazy {
        network.getAllByName(root.host).firstOrNull(::privateSmbAddress)
            ?: throw SmbFailure("Enter the private network address of your NAS or PC.")
    }

    @Synchronized fun credentials(): AuthenticationContext {
        if (revoked) throw SmbFailure("Disconnected")
        if (user == null) return AuthenticationContext.guest()
        return AuthenticationContext(user.substringAfter('\\'), password, user.substringBefore('\\', ""))
    }

    @Synchronized fun attach(link: SmbLink) {
        if (revoked) throw SmbFailure("Disconnected")
        connections.add(link)
    }

    @Synchronized fun detach(link: SmbLink) { connections.remove(link) }

    @Synchronized override fun close() {
        connections.forEach { it.abort() }
        connections.clear()
        revoked = true
        password.fill('\u0000')
    }
}

internal class SmbLink(private val access: SmbAccess) : ProxySocketFactory(), Closeable {
    @Volatile var aborted = false
        private set
    @Volatile private var socket: Socket? = null
    private var client: SMBClient? = null

    // Keep the socket reachable even during connect, before SMBJ registers a connection.
    override fun createSocket(host: String, port: Int): Socket {
        val peer = access.address
        if (port != access.root.port || host != peer.hostAddress) throw SmbFailure("Unexpected server")
        val next = access.network.socketFactory.createSocket()
        socket = next
        if (aborted) throw SmbFailure("Disconnected")
        next.connect(InetSocketAddress(peer, port), 5000)
        return next
    }

    fun connect(): DiskShare {
        access.attach(this)
        val ip = access.address.hostAddress ?: throw SmbFailure("Unknown address")
        val config = SmbConfig.builder().withSocketFactory(this).withAuthenticators(SmbAuthentication)
            .withSigningRequired(!access.guest).withDfsEnabled(false).withDirectoryLeasingEnabled(false)
            // The packet reader waits even during pause. Bound requests, not idle time.
            .withTimeout(12, TimeUnit.SECONDS).withSoTimeout(0).build()
        val smb = SMBClient(config)
        client = smb
        val connection = smb.connect(ip, access.root.port)
        val auth = access.credentials()
        val session = try {
            connection.authenticate(auth)
        } finally {
            auth.password.fill('\u0000')
        }
        if (!access.guest && (session.isAnonymous || session.isGuest)) {
            throw SmbFailure("Sign-in failed. The server offered guest access only.")
        }
        return session.connectShare(access.root.share) as? DiskShare
            ?: throw SmbFailure("Choose a shared folder.")
    }

    fun abort() {
        aborted = true
        try { socket?.close() } catch (_: IOException) { /* Already disconnected. */ }
    }

    // Each link owns exactly one SMBJ client. Closing it also releases sessions and open trees.
    override fun close() {
        try {
            client?.close()
        } finally {
            abort()
            access.detach(this)
        }
    }
}

internal data class SmbEntry(val name: String, val folder: Boolean)

internal fun SmbLink.list(path: SmbLocation): List<SmbEntry> {
    val rows = mutableListOf<SmbEntry>()
    val attrs = setOf(AccessMask.FILE_LIST_DIRECTORY, AccessMask.FILE_READ_ATTRIBUTES, AccessMask.FILE_READ_EA)
    connect().openDirectory(path.folder, attrs, null, SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OPEN, null)
        .use { directory ->
            for (info in directory) {
                if (aborted) throw SmbFailure("Disconnected")
                val name = info.fileName
                val folder = info.fileAttributes and 0x10L != 0L
                val reparsePoint = info.fileAttributes and 0x400L != 0L
                if (reparsePoint || path.child(name) == null || (!folder && !smbMediaName(name))) continue
                if (rows.size >= 20_000) throw SmbFailure("Over 20,000 entries. Enter a subfolder in Share path.")
                rows.add(SmbEntry(name, folder))
            }
        }
    return rows.sortedWith(compareByDescending<SmbEntry> { it.folder }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name })
}
