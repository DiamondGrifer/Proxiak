package dev.sora.protohax

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File

class MainActivity : Activity() {

	private val handler = Handler(Looper.getMainLooper())
	private lateinit var hostInput: EditText
	private lateinit var portInput: EditText
	private lateinit var offlineButton: RadioButton
	private lateinit var xboxButton: RadioButton
	private lateinit var loginButton: Button
	private lateinit var startButton: Button
	private lateinit var statusText: TextView

	private val prefs by lazy { getSharedPreferences("settings", Context.MODE_PRIVATE) }

	private val refresh = object : Runnable {
		override fun run() {
			updateUi()
			handler.postDelayed(this, 1000)
		}
	}

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		buildUi()

		if (Build.VERSION.SDK_INT >= 33) {
			requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
		}
	}

	override fun onResume() {
		super.onResume()
		handler.post(refresh)
	}

	override fun onPause() {
		super.onPause()
		saveSettings()
		handler.removeCallbacks(refresh)
	}

	private fun buildUi() {
		val dp = resources.displayMetrics.density
		fun Int.px() = (this * dp).toInt()

		val root = LinearLayout(this).apply {
			orientation = LinearLayout.VERTICAL
			setPadding(20.px(), 32.px(), 20.px(), 20.px())
		}

		fun label(text: String, size: Float = 14f) = TextView(this).apply {
			this.text = text
			textSize = size
			setPadding(0, 12.px(), 0, 4.px())
		}

		root.addView(label("ProtoHax", 26f))

		root.addView(label("Адрес сервера"))
		hostInput = EditText(this).apply {
			hint = "например play.example.com"
			setSingleLine()
			inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
			setText(prefs.getString("host", ""))
		}
		root.addView(hostInput)

		root.addView(label("Порт"))
		portInput = EditText(this).apply {
			hint = "19132"
			setSingleLine()
			inputType = InputType.TYPE_CLASS_NUMBER
			setText(prefs.getString("port", "19132"))
		}
		root.addView(portInput)

		root.addView(label("Вход"))
		val group = RadioGroup(this)
		offlineButton = RadioButton(this).apply {
			text = "Оффлайн (только серверы без Xbox-авторизации)"
			id = 1
		}
		xboxButton = RadioButton(this).apply {
			text = "Xbox-аккаунт"
			id = 2
		}
		group.addView(offlineButton)
		group.addView(xboxButton)
		group.check(if (prefs.getBoolean("xbox", false)) 2 else 1)
		root.addView(group)

		loginButton = Button(this).apply {
			setOnClickListener { startActivity(Intent(this@MainActivity, XboxLoginActivity::class.java)) }
		}
		root.addView(loginButton)

		startButton = Button(this).apply {
			setOnClickListener { toggle() }
		}
		root.addView(startButton, LinearLayout.LayoutParams(
			ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
		).apply { topMargin = 16.px() })

		statusText = label("")
		root.addView(statusText)

		root.addView(label(
			"Как пользоваться:\n" +
				"1. Укажи адрес сервера и нажми «Запустить».\n" +
				"2. В Minecraft добавь сервер: адрес 127.0.0.1, порт ${RelayService.LOCAL_PORT}, и зайди на него.\n" +
				"3. Модули включаются в чате игры: -t <модуль> (например -t fly)."
		))

		setContentView(ScrollView(this).apply { addView(root) })
	}

	private fun isXbox() = xboxButton.isChecked

	private fun saveSettings() {
		prefs.edit()
			.putString("host", hostInput.text.toString().trim())
			.putString("port", portInput.text.toString().trim())
			.putBoolean("xbox", isXbox())
			.apply()
	}

	private fun toggle() {
		if (RelayService.running) {
			startService(Intent(this, RelayService::class.java).setAction(RelayService.ACTION_STOP))
			return
		}

		val host = hostInput.text.toString().trim()
		val port = portInput.text.toString().trim().toIntOrNull() ?: 19132
		if (host.isEmpty()) {
			Toast.makeText(this, "Введи адрес сервера", Toast.LENGTH_SHORT).show()
			return
		}
		saveSettings()
		RelayService.running = true
		startForegroundService(
			Intent(this, RelayService::class.java)
				.putExtra(RelayService.EXTRA_HOST, host)
				.putExtra(RelayService.EXTRA_PORT, port)
				.putExtra(RelayService.EXTRA_XBOX, isXbox())
		)
	}

	private fun updateUi() {
		val loggedIn = File(filesDir, RelayService.TOKEN_FILE).exists()
		loginButton.text = if (loggedIn) "Сменить Xbox-аккаунт (уже выполнен вход)" else "Войти в Xbox"
		startButton.text = if (RelayService.running) "Остановить" else "Запустить"
		statusText.text = "Статус: ${RelayService.status}"
	}
}
