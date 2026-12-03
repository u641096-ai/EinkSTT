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
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity(), RecognitionListener {
    private var recognizer: SpeechRecognizer? = null
    private val buffer = StringBuilder()
    private var currentPartial = ""
    private lateinit var statusView: TextView
    private lateinit var testView: TextView
    private var isTestVisible = false
    private var isDone = false

    private lateinit var audioManager: AudioManager
    private var origMusicVol = 0
    private var origNotifVol = 0
    private var origSystemVol = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setBackgroundDrawableResource(android.R.color.white)

        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        muteSystemBeeps()

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundColor(Color.WHITE)
            setPadding(40, 80, 40, 40)
        }

        statusView = TextView(this).apply {
            text = "[ 준비중.. ]"
            textSize = 26f
            setTextColor(Color.BLACK)
            setBackgroundColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 50)
        }

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.WHITE)
        }

        val testBtn = createEinkButton("STT확인").apply {
            setOnClickListener {
                isTestVisible = !isTestVisible
                testView.visibility = if (isTestVisible) View.VISIBLE else View.GONE
                updateTestText()
            }
        }

        val spacer = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(24, 1)
        }

        val closeBtn = createEinkButton("저장/창닫기").apply {
            setOnClickListener { finishAndSave() }
        }

        testView = TextView(this).apply {
            text = ""
            textSize = 18f
            setTextColor(Color.BLACK)
            setBackgroundColor(Color.WHITE)
            gravity = Gravity.START
            visibility = View.GONE
            setPadding(20, 40, 20, 20)
        }

        btnRow.addView(testBtn)
        btnRow.addView(spacer)
        btnRow.addView(closeBtn)
        layout.addView(statusView)
        layout.addView(btnRow)
        layout.addView(testView)
        setContentView(layout)

        val perms = arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.WRITE_EXTERNAL_STORAGE)
        if (perms.any { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }) {
            requestPermissions(perms, 100)
        } else {
            startListeningLoop()
        }
    }

    private fun createEinkButton(label: String): Button {
        val border = GradientDrawable().apply {
            setColor(Color.WHITE)
            setStroke(3, Color.BLACK)
            cornerRadius = 24f
        }
        return Button(this).apply {
            text = label
            textSize = 18f
            setTextColor(Color.BLACK)
            background = border
            stateListAnimator = null
            setPadding(45, 25, 45, 25)
        }
    }

    private fun muteSystemBeeps() {
        try {
            origMusicVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
            origNotifVol = audioManager.getStreamVolume(AudioManager.STREAM_NOTIFICATION)
            origSystemVol = audioManager.getStreamVolume(AudioManager.STREAM_SYSTEM)
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)
            audioManager.setStreamVolume(AudioManager.STREAM_NOTIFICATION, 0, 0)
            audioManager.setStreamVolume(AudioManager.STREAM_SYSTEM, 0, 0)
        } catch (_: Exception) {}
    }

    private fun restoreSystemBeeps() {
        try {
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, origMusicVol, 0)
            audioManager.setStreamVolume(AudioManager.STREAM_NOTIFICATION, origNotifVol, 0)
            audioManager.setStreamVolume(AudioManager.STREAM_SYSTEM, origSystemVol, 0)
        } catch (_: Exception) {}
    }

    private fun updateTestText() {
        if (!isTestVisible) return
        val combined = (buffer.toString() + " " + currentPartial).trim()
        testView.text = if (combined.isEmpty()) "(인식 대기중)" else combined
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        if (grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }) {
            startListeningLoop()
        } else {
            statusView.text = "[ 녹음실패! ]"
            restoreSystemBeeps()
            finish()
        }
    }

    private fun startListeningLoop() {
        if (isDone) return
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            statusView.text = "[ 녹음실패! ]"
            return
        }
        if (recognizer == null) {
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
        recognizer?.startListening(intent)
    }

    override fun onReadyForSpeech(params: Bundle?) {
        if (statusView.text != "[ 녹음중.. ]") {
            statusView.text = "[ 녹음중.. ]"
        }
    }
    override fun onBeginningOfSpeech() {}
    override fun onRmsChanged(rmsdB: Float) {}
    override fun onBufferReceived(buffer: ByteArray?) {}
    override fun onEndOfSpeech() {}

    override fun onError(error: Int) {
        if (isDone) return
        if (error == SpeechRecognizer.ERROR_AUDIO || error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
            statusView.text = "[ 녹음실패! ]"
        } else if (error != SpeechRecognizer.ERROR_NO_MATCH && error != SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
            statusView.text = "[ 오류! ]"
        }
        startListeningLoop()
    }

    override fun onResults(results: Bundle?) {
        val part = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()
        if (!part.isNullOrEmpty()) {
            if (buffer.isNotEmpty()) buffer.append(" ")
            buffer.append(part)
        }
        currentPartial = ""
        updateTestText()
        if (!isDone) startListeningLoop()
    }

    override fun onPartialResults(partialResults: Bundle?) {
        val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()
        if (!partial.isNullOrEmpty()) {
            currentPartial = partial
            updateTestText()
        }
    }

    override fun onEvent(eventType: Int, params: Bundle?) {}

    override fun onBackPressed() {
        finishAndSave()
    }

    override fun onDestroy() {
        restoreSystemBeeps()
        super.onDestroy()
    }

    private fun finishAndSave() {
        if (isDone) return
        isDone = true
        recognizer?.destroy()
        restoreSystemBeeps()
        val finalText = (buffer.toString() + " " + currentPartial).trim()
        if (finalText.isNotEmpty()) {
            try {
                val cleanChars = finalText.replace(Regex("[\\s\\\\/:*?\"<>|.]"), "")
                val keyword = cleanChars.take(6).ifEmpty { "메모" }
                val dateStr = SimpleDateFormat("yyMMdd", Locale.getDefault()).format(Date())
                val fileName = "stt${dateStr}_${keyword}.txt"
                val dir = File(Environment.getExternalStorageDirectory(), "VoiceMemo")
                if (!dir.exists()) dir.mkdirs()
                File(dir, fileName).appendText(finalText + "\n")
                Toast.makeText(this, "저장됨: $fileName", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(this, "저장 오류: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
        finish()
    }
}
