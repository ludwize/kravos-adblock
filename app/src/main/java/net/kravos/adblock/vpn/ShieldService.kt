package net.kravos.adblock.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.system.OsConstants
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import net.kravos.adblock.App
import net.kravos.adblock.R
import net.kravos.adblock.data.AppRule
import net.kravos.adblock.data.Filter
import net.kravos.adblock.data.Http
import net.kravos.adblock.data.LogEntry
import net.kravos.adblock.data.Stats
import net.kravos.adblock.data.Verdict
import net.kravos.adblock.ui.MainActivity
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * Local DNS-only VPN. Only the virtual DNS address is routed into the TUN, so all other traffic
 * never touches this app: no packet forwarding, no battery or data overhead.
 */
class ShieldService : VpnService() {
    companion object {
        const val ACTION_START = "net.kravos.adblock.START"
        const val ACTION_STOP = "net.kravos.adblock.STOP"
        const val ACTION_PAUSE = "net.kravos.adblock.PAUSE"
        const val ACTION_RESUME = "net.kravos.adblock.RESUME"
        const val ACTION_RESTART = "net.kravos.adblock.RESTART"
        private const val CHANNEL = "shield"
        private const val NOTIF_ID = 17
        private const val DNS4 = "10.111.222.1"
        private const val DNS6 = "fd11:2233:4455::1"

        val running = MutableStateFlow(false)

        fun start(ctx: Context) {
            val i = Intent(ctx, ShieldService::class.java).setAction(ACTION_START)
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
        }

        fun stop(ctx: Context) {
            ctx.startService(Intent(ctx, ShieldService::class.java).setAction(ACTION_STOP))
        }

        fun pause(ctx: Context, minutes: Int) {
            ctx.startService(Intent(ctx, ShieldService::class.java).setAction(ACTION_PAUSE).putExtra("min", minutes))
        }

        fun restart(ctx: Context) {
            ctx.startService(Intent(ctx, ShieldService::class.java).setAction(ACTION_RESTART))
        }

        fun resume(ctx: Context) {
            ctx.startService(Intent(ctx, ShieldService::class.java).setAction(ACTION_RESUME))
        }
    }

    private lateinit var app: App
    private var tun: ParcelFileDescriptor? = null
    private var reader: Thread? = null
    @Volatile private var alive = false
    private var out: FileOutputStream? = null
    private val outLock = Any()
    private val dns4: ByteArray = InetAddress.getByName(DNS4).address
    private val dns6: ByteArray = InetAddress.getByName(DNS6).address
    private lateinit var pool: ThreadPoolExecutor
    private lateinit var nets: NetTracker
    private lateinit var cm: ConnectivityManager
    private val pkgCache = HashMap<Int, String?>()
    private var lastNotif = 0L

    @Volatile private var shuttingDown = false
    private val shutdownRx = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: android.content.Context, i: Intent) { shuttingDown = true; Log.i(Http.TAG, "device shutdown") }
    }

    override fun onCreate() {
        super.onCreate()
        app = application as App
        cm = getSystemService(ConnectivityManager::class.java)
        val f = android.content.IntentFilter().apply { addAction(Intent.ACTION_SHUTDOWN); addAction("android.intent.action.REBOOT") }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(shutdownRx, f, RECEIVER_EXPORTED) else @Suppress("UnspecifiedRegisterReceiverFlag") registerReceiver(shutdownRx, f)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                Log.i(Http.TAG, "stop requested")
                app.prefs.vpnWanted.value = false
                shutdown()
                return START_NOT_STICKY
            }
            ACTION_RESTART -> {
                if (alive) { teardown(); startShield() }
                return START_STICKY
            }
            ACTION_PAUSE, ACTION_RESUME -> {
                if (intent.action == ACTION_PAUSE) {
                    app.prefs.pausedUntil.value = System.currentTimeMillis() + intent.getIntExtra("min", 15) * 60_000L
                } else {
                    app.prefs.pausedUntil.value = 0
                }
                if (alive) notify(true) else startShield()
                return START_STICKY
            }
            else -> startShield()
        }
        return START_STICKY
    }

    private fun startShield() {
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, buildNotification(), android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, buildNotification())
        }
        if (alive) return
        if (prepare(this) != null) { // consent was revoked
            Log.i(Http.TAG, "no VPN consent")
            app.prefs.vpnWanted.value = false
            shutdown()
            return
        }
        nets = NetTracker(this).also { it.start() }
        app.resolver = Resolver(app.prefs, nets)
        pool = ThreadPoolExecutor(2, 6, 20, TimeUnit.SECONDS, ArrayBlockingQueue(256), ThreadPoolExecutor.DiscardOldestPolicy())
        pool.allowCoreThreadTimeOut(true)

        val b = Builder()
            .setSession("Štit")
            .setMtu(1500)
            .addAddress("10.111.222.2", 32)
            .addDnsServer(DNS4)
            .addRoute(DNS4, 32)
            .setBlocking(true)
        if (app.prefs.ipv6.value) {
            b.addAddress("fd11:2233:4455::2", 128).addDnsServer(DNS6).addRoute(DNS6, 128)
        }
        if (Build.VERSION.SDK_INT >= 29) b.setMetered(false)
        // The app's own traffic (list downloads, DoH, YouTube client) never goes through the filter.
        runCatching { b.addDisallowedApplication(packageName) }
        app.prefs.appRules.value.forEach { (pkg, r) ->
            if (r == AppRule.EXCLUDE) runCatching { b.addDisallowedApplication(pkg) }
        }
        b.setConfigureIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))

        val fd = try { b.establish() } catch (e: Exception) { Log.w(Http.TAG, "establish failed: ${e.message}"); null }
        if (fd == null) {
            app.prefs.vpnWanted.value = false
            shutdown()
            return
        }
        tun = fd
        out = FileOutputStream(fd.fileDescriptor)
        alive = true
        running.value = true
        app.prefs.vpnWanted.value = true
        Filter.reload(this, app.prefs)

        val input = FileInputStream(fd.fileDescriptor)
        reader = Thread({
            val buf = ByteArray(2048)
            while (alive) {
                val n = try { input.read(buf) } catch (_: Exception) { -1 }
                if (n < 0) break
                if (n == 0) continue
                // copy before the read buffer is reused
                val copy = buf.copyOf(n)
                val pkt = Packet.parse(copy, n) ?: continue
                try { pool.execute { handle(pkt) } } catch (_: Exception) { }
            }
            if (alive) shutdown()
        }, "shield-reader").also { it.priority = Thread.NORM_PRIORITY; it.start() }
        notify(true)
    }

    private fun isOurDns(p: UdpPacket): Boolean =
        p.dstPort == 53 && (if (p.v6) p.dst.contentEquals(dns6) else p.dst.contentEquals(dns4))

    private fun handle(p: UdpPacket) {
        if (!isOurDns(p)) return
        val t0 = System.nanoTime()
        val query = p.data.copyOfRange(p.dnsOff, p.dnsOff + p.dnsLen)
        val q = Dns.parseQuestion(query, 0, query.size)
        if (q == null) { // not parseable: pass through untouched
            val r = app.resolver?.resolve(query) ?: Dns.servfail(query, 0, null)
            send(p, r)
            return
        }
        val uid = ownerUid(p)
        val pkg = pkgOf(uid)
        val prefs = app.prefs
        val rule = pkg?.let { prefs.appRules.value[it] } ?: AppRule.FILTER
        val paused = System.currentTimeMillis() < prefs.pausedUntil.value
        val nx = prefs.blockMode.value == "nx"
        val keepLog = prefs.logEnabled.value

        var blockedBy: String? = null
        var resp: ByteArray? = null
        var source = ""

        when {
            rule == AppRule.BLOCK_ALL -> blockedBy = "Pravilo aplikacije"
            rule == AppRule.BLOCK_WIFI && !nets.isMobile -> blockedBy = "Pravilo aplikacije (Wi-Fi)"
            rule == AppRule.BLOCK_MOBILE && nets.isMobile -> blockedBy = "Pravilo aplikacije (mobilni)"
            paused || rule == AppRule.ALLOW -> { }
            else -> {
                val m = Filter.match(q.name)
                when (m?.verdict) {
                    Verdict.BLOCK -> blockedBy = m.source
                    Verdict.REWRITE -> { resp = Dns.rewrite(query, 0, q, m.addr!!); source = m.source }
                    Verdict.ALLOW -> source = "Dozvoljeno: " + m.source
                    null -> { }
                }
            }
        }

        if (blockedBy != null) {
            resp = Dns.blocked(query, 0, q, nx)
            source = blockedBy
        } else if (resp == null) {
            val key = q.name + ":" + q.type
            val id0 = query[0].toInt() and 0xFF
            val id1 = query[1].toInt() and 0xFF
            resp = app.resolver?.cached(key, id0, id1)
            if (resp == null) {
                resp = app.resolver?.resolve(query)
                if (resp != null) app.resolver?.store(key, resp)
            }
            if (resp == null) resp = Dns.servfail(query, 0, q)
        }
        send(p, resp)

        val ms = ((System.nanoTime() - t0) / 1_000_000).toInt()
        Stats.record(LogEntry(System.currentTimeMillis(), q.name, q.type, blockedBy != null, pkg, ms, source), keepLog)
        Stats.maybeSave(this)
        val now = System.currentTimeMillis()
        if (blockedBy != null && now - lastNotif > 15_000) { lastNotif = now; notify(false) }
    }

    private fun send(p: UdpPacket, payload: ByteArray) {
        val pkt = Packet.reply(p, payload)
        synchronized(outLock) { runCatching { out?.write(pkt) } }
    }

    private fun ownerUid(p: UdpPacket): Int {
        if (Build.VERSION.SDK_INT < 29) return -1
        return try {
            cm.getConnectionOwnerUid(
                OsConstants.IPPROTO_UDP,
                InetSocketAddress(InetAddress.getByAddress(p.src), p.srcPort),
                InetSocketAddress(InetAddress.getByAddress(p.dst), p.dstPort),
            )
        } catch (_: Exception) { -1 }
    }

    private fun pkgOf(uid: Int): String? {
        if (uid < 0) return null
        synchronized(pkgCache) {
            if (pkgCache.containsKey(uid)) return pkgCache[uid]
            val names = runCatching { packageManager.getPackagesForUid(uid) }.getOrNull()
            val n = names?.firstOrNull()
            pkgCache[uid] = n
            return n
        }
    }

    private fun teardown() {
        alive = false
        running.value = false
        runCatching { reader?.interrupt() }
        runCatching { tun?.close() }
        tun = null
        if (::pool.isInitialized) pool.shutdownNow()
        if (::nets.isInitialized) nets.stop()
        Stats.maybeSave(this, true)
    }

    private fun shutdown() {
        teardown()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onRevoke() {
        Log.i(Http.TAG, "onRevoke shuttingDown=$shuttingDown")
        // A power-off also tears the VPN down; only a real revoke (another VPN, user disconnect) forgets the wish.
        if (!shuttingDown) app.prefs.vpnWanted.value = false
        shutdown()
        super.onRevoke()
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(shutdownRx) }
        Log.i(Http.TAG, "service destroyed wanted=${app.prefs.vpnWanted.value}")
        alive = false
        running.value = false
        runCatching { tun?.close() }
        super.onDestroy()
    }

    // ---- notification ----
    private fun notify(force: Boolean) {
        if (!force && !alive) return
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID, buildNotification())
    }

    private fun buildNotification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Zaštita", NotificationManager.IMPORTANCE_MIN).apply {
                setShowBadge(false)
                description = "Prikazuje da je Štit uključen"
            })
        }
        val paused = System.currentTimeMillis() < app.prefs.pausedUntil.value
        val today = Stats.today()
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val actionIntent = Intent(this, ShieldService::class.java).setAction(if (paused) ACTION_RESUME else ACTION_PAUSE)
        val b = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_tile)
            .setContentTitle(if (paused) "Štit je pauziran" else "Štit je uključen")
            .setContentText("Blokirano danas: ${today[1]} od ${today[0]} upita")
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(
                Notification.Action.Builder(
                    null, if (paused) "Nastavi" else "Pauza 15 min",
                    PendingIntent.getService(this, 1, actionIntent.putExtra("min", 15), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
                ).build(),
            )
            .addAction(
                Notification.Action.Builder(
                    null, "Isključi",
                    PendingIntent.getService(this, 2, Intent(this, ShieldService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE),
                ).build(),
            )
        return b.build()
    }
}
