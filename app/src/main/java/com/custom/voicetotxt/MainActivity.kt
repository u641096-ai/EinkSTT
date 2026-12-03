package com.custom.voicetotxt

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity(), RecognitionListener {
    private var recognizer: SpeechRecognizer? = null
    private val buffer = StringBuilder()
    private var firstChunk = ""
    private var currentPartial = ""
    private lateinit var statusView: TextView
    private lateinit var testView: TextView
    private var isTestVisible = false
    private var isDone = false

    private var speechStartTime = 0L
    private var lastSpeechEndTime = 0L

    private val handler = Handler(Looper.getMainLooper())
    private val restartRunnable = Runnable { startListeningNow(false) }
    private val recreateRunnable = Runnable { startListeningNow(true) }
    private val silenceTimeoutMs = 10 * 60 * 1000L
    private val autoSleepRunnable = Runnable { finishAndSave() }

    private lateinit var audioManager: AudioManager
    private var isMuted = false
    private var origMusicVol = 0
    private var origNotifVol = 0
    private var origSystemVol = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.apply {
            addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS)
            addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
            statusBarColor = Color.WHITE
            @Suppress("DEPRECATION")
            decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
            setBackgroundDrawableResource(android.R.color.white)
        }

        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        muteSystemBeeps()

        val rootLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
            setPadding(36, 36, 36, 36)
        }

        statusView = TextView(this).apply {
            text = "[ 준비중.. ]"
            textSize = 24f
            setTextColor(Color.BLACK)
            setBackgroundColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 10, 0, 30)
        }

        val boxBorder = GradientDrawable().apply {
            setColor(Color.WHITE)
            setStroke(2, Color.BLACK)
            cornerRadius = 16f
        }

        val scrollView = ScrollView(this).apply {
            background = boxBorder
            setPadding(28, 28, 28, 28)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            ).apply {
                setMargins(0, 0, 0, 24)
            }
        }

        testView = TextView(this).apply {
            text = ""
            textSize = 18f
            setTextColor(Color.BLACK)
            setBackgroundColor(Color.WHITE)
            gravity = Gravity.START
            visibility = View.GONE
        }

        scrollView.addView(testView)

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val testBtn = createEinkButton("녹음 확인").apply {
            setOnClickListener {
                isTestVisible = !isTestVisible
                testView.visibility = if (isTestVisible) View.VISIBLE else View.GONE
                updateTestText()
            }
        }

        val spacer = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(28, 1)
        }

        val closeBtn = createEinkButton("저장 닫기").apply {
            setOnClickListener { finishAndSave() }
        }

        btnRow.addView(testBtn)
        btnRow.addView(spacer)
        btnRow.addView(closeBtn)

        rootLayout.addView(statusView)
        rootLayout.addView(scrollView)
        rootLayout.addView(btnRow)
        setContentView(rootLayout)

        resetAutoSleepTimer()

        val perms = arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.WRITE_EXTERNAL_STORAGE)
        if (perms.any { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }) {
            requestPermissions(perms, 100)
        } else {
            startListeningNow(true)
        }
    }







        private fun resetAutoSleepTimer() {
        if (isDone) return
        handler.removeCallbacks(autoSleepRunnable)
        handler.postDelayed(autoSleepRunnable, silenceTimeoutMs)
    }

    private fun createEinkButton(label: String): Button {
        val border = GradientDrawable().apply {
            setColor(Color.WHITE)
            setStroke(2, Color.BLACK)
            cornerRadius = 12f
        }
        return Button(this).apply {
            text = label
            textSize = 16f
            setTextColor(Color.BLACK)
            background = border
            stateListAnimator = null
            minWidth = 0
            minimumWidth = 0
            minHeight = 0
            minimumHeight = 0
            setPadding(36, 18, 36, 18)
        }
    }

    private fun muteSystemBeeps() {
        if (isMuted) return
        try {
            origMusicVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
            origNotifVol = audioManager.getStreamVolume(AudioManager.STREAM_NOTIFICATION)
            origSystemVol = audioManager.getStreamVolume(AudioManager.STREAM_SYSTEM)
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)
            audioManager.setStreamVolume(AudioManager.STREAM_NOTIFICATION, 0, 0)
            audioManager.setStreamVolume(AudioManager.STREAM_SYSTEM, 0, 0)
            isMuted = true
        } catch (_: Exception) {}
    }

    private fun restoreSystemBeepsDelayed() {
        Handler(Looper.getMainLooper()).postDelayed({
            if (!isMuted) return@postDelayed
            try {
                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, origMusicVol, 0)
                audioManager.setStreamVolume(AudioManager.STREAM_NOTIFICATION, origNotifVol, 0)
                audioManager.setStreamVolume(AudioManager.STREAM_SYSTEM, origSystemVol, 0)
                isMuted = false
            } catch (_: Exception) {}
        }, 800)
    }

    private fun updateTestText() {
        if (!isTestVisible) return
        val sep = if (buffer.isEmpty() || currentPartial.isEmpty()) "" else " "
        val combined = (buffer.toString() + sep + currentPartial).trim()
        testView.text = if (combined.isEmpty()) "(인식 대기중)" else combined
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        if (grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }) {
            startListeningNow(true)
        } else {
            statusView.text = "[ 녹음실패! ]"
            restoreSystemBeepsDelayed()
            finish()
        }
    }

    private fun scheduleRestart(delayMs: Long, recreate: Boolean = false) {
        if (isDone) return
        handler.removeCallbacks(restartRunnable)
        handler.removeCallbacks(recreateRunnable)
        handler.postDelayed(if (recreate) recreateRunnable else restartRunnable, delayMs)
    }

    private fun startListeningNow(forceRecreate: Boolean) {
        if (isDone) return
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            statusView.text = "[ 녹음실패! ]"
            return
        }
        if (forceRecreate || recognizer == null) {
            try {
                recognizer?.cancel()
                recognizer?.destroy()
            } catch (_: Exception) {}
            recognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
                setRecognitionListener(this@MainActivity)
            }
        }

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ko-KR")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 10000L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 10000L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 15000L)
        }
        try {
            recognizer?.startListening(intent)
        } catch (_: Exception) {
            scheduleRestart(200, true)
        }
    }








        override fun onReadyForSpeech(params: Bundle?) {
        if (statusView.text != "[ 녹음중.. ]") {
            statusView.text = "[ 녹음중.. ]"
        }
    }

    override fun onBeginningOfSpeech() {
        if (speechStartTime == 0L) {
            speechStartTime = System.currentTimeMillis()
        }
    }

    override fun onRmsChanged(rmsdB: Float) {}
    override fun onBufferReceived(buffer: ByteArray?) {}
    override fun onEndOfSpeech() {}

    private fun appendChunk(rawText: String) {
        val clean = rawText.trim().trimEnd('.')
        if (clean.isEmpty()) return
        if (firstChunk.isEmpty()) {
            firstChunk = clean
        }
        if (buffer.isNotEmpty()) {
            val start = if (speechStartTime > 0L) speechStartTime else System.currentTimeMillis()
            val gap = start - lastSpeechEndTime
            if (gap >= 3000L) {
                buffer.append(". ")
            } else {
                buffer.append(" ")
            }
        }
        buffer.append(clean)
        lastSpeechEndTime = System.currentTimeMillis()
        speechStartTime = 0L
        saveTempBackup()
        resetAutoSleepTimer()
    }

    override fun onError(error: Int) {
        if (isDone) return
        if (currentPartial.isNotEmpty()) {
            appendChunk(currentPartial)
            currentPartial = ""
            updateTestText()
        }
        if (error == SpeechRecognizer.ERROR_AUDIO || error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
            statusView.text = "[ 녹음실패! ]"
            scheduleRestart(300, true)
        } else if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY || error == SpeechRecognizer.ERROR_CLIENT) {
            scheduleRestart(150, true)
        } else {
            if (error != SpeechRecognizer.ERROR_NO_MATCH && error != SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                statusView.text = "[ 오류! ]"
            }
            startListeningNow(false)
        }
    }

    override fun onResults(results: Bundle?) {
        if (isDone) return
        val part = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()
        if (!part.isNullOrEmpty()) {
            appendChunk(part)
        }
        currentPartial = ""
        updateTestText()
        startListeningNow(false)
    }

    override fun onPartialResults(partialResults: Bundle?) {
        if (isDone) return
        val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()
        if (!partial.isNullOrEmpty()) {
            if (speechStartTime == 0L) {
                speechStartTime = System.currentTimeMillis()
            }
            currentPartial = partial
            resetAutoSleepTimer()
            updateTestText()
        }
    }

    override fun onEvent(eventType: Int, params: Bundle?) {}

    override fun onBackPressed() {
        finishAndSave()
    }

    override fun onDestroy() {
        isDone = true
        handler.removeCallbacksAndMessages(null)
        try {
            recognizer?.cancel()
            recognizer?.destroy()
            recognizer = null
        } catch (_: Exception) {}
        restoreSystemBeepsDelayed()
        super.onDestroy()
    }

    private fun saveTempBackup() {
        try {
            val dir = File(Environment.getExternalStorageDirectory(), "VoiceMemo")
            if (!dir.exists()) dir.mkdirs()
            File(dir, ".autosave_temp.txt").writeText(buffer.toString())
        } catch (_: Exception) {}
    }

    private fun finishAndSave() {
        if (isDone) return
        isDone = true
        handler.removeCallbacksAndMessages(null)
        try {
            recognizer?.cancel()
            recognizer?.destroy()
            recognizer = null
        } catch (_: Exception) {}

        if (currentPartial.isNotEmpty()) {
            appendChunk(currentPartial)
            currentPartial = ""
        }

        val tempFile = File(Environment.getExternalStorageDirectory(), "VoiceMemo/.autosave_temp.txt")
        var finalText = buffer.toString().trim()
        if (finalText.isEmpty() && tempFile.exists()) {
            finalText = tempFile.readText().trim()
        }

        if (finalText.isNotEmpty()) {
            if (!finalText.endsWith(".")) {
                finalText += "."
            }
            try {
                val baseForKeyword = firstChunk.ifEmpty { finalText }
                val cleanChars = baseForKeyword.filter { it.isLetterOrDigit() }
                val keyword = cleanChars.take(10).ifEmpty { "메모" }
                val dateStr = SimpleDateFormat("yyMMdd", Locale.getDefault()).format(Date())
                val fileName = "stt${dateStr}_${keyword}.txt"
                val dir = File(Environment.getExternalStorageDirectory(), "VoiceMemo")
                if (!dir.exists()) dir.mkdirs()
                File(dir, fileName).appendText(finalText + "\n")
                if (tempFile.exists()) tempFile.delete()
                Toast.makeText(this, "저장됨: $fileName", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(this, "저장 오류: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        } else {
            Toast.makeText(this, "인식된 내용이 없습니다.", Toast.LENGTH_SHORT).show()
        }
        restoreSystemBeepsDelayed()
        finish()
    }
}
