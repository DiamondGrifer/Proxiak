package dev.sora.protohax

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.IBinder
import dev.sora.relay.MinecraftRelay
import dev.sora.relay.MinecraftRelayListener
import dev.sora.relay.cheat.command.CommandManager
import dev.sora.relay.cheat.command.impl.CommandDownloadWorld
import dev.sora.relay.cheat.config.ConfigManagerFileSystem
import dev.sora.relay.cheat.config.section.ConfigSectionModule
import dev.sora.relay.cheat.module.ModuleManager
import dev.sora.relay.cheat.module.impl.misc.ModuleResourcePackSpoof
import dev.sora.relay.game.GameSession
import dev.sora.relay.session.MinecraftRelaySession
import dev.sora.relay.session.listener.RelayListenerAutoCodec
import dev.sora.relay.session.listener.RelayListenerEncryptedSession
import dev.sora.relay.session.listener.RelayListenerNetworkSettings
import dev.sora.relay.session.listener.xbox.RelayListenerXboxLogin
import dev.sora.relay.session.listener.xbox.XboxDeviceInfo
import dev.sora.relay.session.listener.xbox.cache.XboxIdentityTokenCacheFileSystem
import java.io.File
import java.net.InetSocketAddress
import java.util.Timer
import kotlin.concurrent.schedule
import kotlin.concurrent.thread

/**
 * Runs the relay in the background.
 * Minecraft connects to 127.0.0.1:[LOCAL_PORT], the relay forwards everything to the real server.
 */
class RelayService : Service() {

	private var relay: MinecraftRelay? = null
	private var timer: Timer? = null
	private var configManager: ConfigManagerFileSystem? = null

	override fun onBind(intent: Intent?): IBinder? = null

	override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
		if (intent?.action == ACTION_STOP) {
			status = "Остановлено"
			thread {
				stopRelay()
				running = false
			}
			stopForeground(STOP_FOREGROUND_REMOVE)
			stopSelf()
			return START_NOT_STICKY
		}

		val host = intent?.getStringExtra(EXTRA_HOST).orEmpty()
		val port = intent?.getIntExtra(EXTRA_PORT, 19132) ?: 19132
		val xbox = intent?.getBooleanExtra(EXTRA_XBOX, false) ?: false

		startForeground(NOTIFICATION_ID, buildNotification())
		running = true
		status = "Запуск..."

		thread {
			try {
				startRelay(host, port, xbox)
				status = "Работает. В Minecraft: 127.0.0.1, порт $LOCAL_PORT"
			} catch (t: Throwable) {
				t.printStackTrace()
				status = "Ошибка: ${t.message ?: t.toString()}"
				stopRelay()
				running = false
				stopForeground(STOP_FOREGROUND_REMOVE)
				stopSelf()
			}
		}
		return START_NOT_STICKY
	}

	override fun onDestroy() {
		thread { stopRelay() }
		super.onDestroy()
	}

	private fun startRelay(host: String, port: Int, xbox: Boolean) {
		stopRelay()

		val gameSession = craftSession()
		val dst = InetSocketAddress(host, port)
		if (dst.isUnresolved) error("Не удалось найти сервер: $host")

		val tokenFile = File(filesDir, TOKEN_FILE)
		var loginThread: Thread? = null
		val sessionEncryptor: RelayListenerEncryptedSession = if (xbox) {
			if (!tokenFile.exists()) error("Сначала войди в Xbox-аккаунт")
			val deviceInfo = XboxDeviceInfo.DEVICE_NINTENDO
			RelayListenerXboxLogin({
				val (accessToken, refreshToken) = deviceInfo.refreshToken(tokenFile.readText())
				tokenFile.writeText(refreshToken)
				accessToken
			}, deviceInfo).also {
				it.tokenCache = XboxIdentityTokenCacheFileSystem(File(filesDir, ".token_cache.json"), "account")
				loginThread = thread {
					try {
						it.forceFetchChain()
					} catch (t: Throwable) {
						t.printStackTrace()
						status = "Ошибка входа в Xbox: ${t.message ?: t}"
					}
				}
			}
		} else {
			RelayListenerEncryptedSession()
		}

		val newRelay = MinecraftRelay(object : MinecraftRelayListener {
			override fun onSessionCreation(session: MinecraftRelaySession): InetSocketAddress {
				session.listeners.add(RelayListenerNetworkSettings(session))
				session.listeners.add(RelayListenerAutoCodec(session))
				gameSession.netSession = session
				session.listeners.add(gameSession)
				loginThread?.also {
					if (it.isAlive) it.join()
					loginThread = null
				}
				sessionEncryptor.session = session
				session.listeners.add(sessionEncryptor)
				return dst
			}
		})
		newRelay.bind(InetSocketAddress("0.0.0.0", LOCAL_PORT))
		relay = newRelay
	}

	@Synchronized
	private fun stopRelay() {
		timer?.cancel()
		timer = null
		configManager?.saveConfig("default")
		configManager = null
		relay?.let {
			try {
				if (it.isRunning) it.stop()
			} catch (t: Throwable) {
				t.printStackTrace()
			}
		}
		relay = null
	}

	private fun craftSession(): GameSession {
		val dataDir = getExternalFilesDir(null) ?: filesDir
		val session = GameSession()

		val moduleManager = ModuleManager(session)
		moduleManager.init()

		val commandManager = CommandManager(session)
		commandManager.init(moduleManager)
		commandManager.registerCommand(CommandDownloadWorld(session.eventManager, File(dataDir, "level")))

		val packDir = File(dataDir, "resource_packs").also { it.mkdirs() }
		ModuleResourcePackSpoof.resourcePackProvider = ModuleResourcePackSpoof.FileSystemResourcePackProvider(packDir)

		val manager = ConfigManagerFileSystem(File(dataDir, "configs"), ".json").apply {
			addSection(ConfigSectionModule(moduleManager))
		}
		manager.loadConfig("default")
		configManager = manager

		// save config automatically
		timer = Timer("config-saver", true).also {
			it.schedule(20000L, 20000L) { manager.saveConfig("default") }
		}

		return session
	}

	private fun buildNotification(): Notification {
		val nm = getSystemService(NotificationManager::class.java)
		nm.createNotificationChannel(NotificationChannel(CHANNEL_ID, "ProtoHax", NotificationManager.IMPORTANCE_LOW))

		val open = PendingIntent.getActivity(
			this, 0, Intent(this, MainActivity::class.java),
			PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
		)
		return Notification.Builder(this, CHANNEL_ID)
			.setContentTitle("ProtoHax работает")
			.setContentText("Minecraft: 127.0.0.1, порт $LOCAL_PORT")
			.setSmallIcon(android.R.drawable.ic_dialog_info)
			.setContentIntent(open)
			.setOngoing(true)
			.build()
	}

	companion object {
		const val ACTION_STOP = "dev.sora.protohax.STOP"
		const val EXTRA_HOST = "host"
		const val EXTRA_PORT = "port"
		const val EXTRA_XBOX = "xbox"

		const val LOCAL_PORT = 19136
		const val TOKEN_FILE = ".ms_refresh_token"

		private const val CHANNEL_ID = "protohax_relay"
		private const val NOTIFICATION_ID = 1

		@Volatile
		var running = false

		@Volatile
		var status = "Остановлено"
	}
}
