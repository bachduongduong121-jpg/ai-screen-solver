package com.example.aiscreenassistant

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.*
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.*
import android.util.Base64
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.Toast
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit
import kotlin.math.abs

class FloatingAssistantService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var floatingButton: Button
    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null

    private var screenWidth = 1080
    private var screenHeight = 2400
    private var screenDensity = 420

    private val serviceScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        initScreenMetrics()
        createFloatingBubble()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val resultCode = intent?.getIntExtra("RESULT_CODE", Activity.RESULT_CANCELED) ?: Activity.RESULT_CANCELED
        val data: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra("DATA", Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra("DATA")
        }

        if (resultCode == Activity.RESULT_OK && data != null) {
            startForegroundNotification()
            val mpManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            mediaProjection = mpManager.getMediaProjection(resultCode, data)
            mediaProjection?.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() {
                    super.onStop()
                    virtualDisplay?.release()
                    imageReader?.close()
                }
            }, Handler(Looper.getMainLooper()))
            setupVirtualDisplay()
        } else {
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun startForegroundNotification() {
        val channelId = "ai_floating_channel"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(channelId, "AI Screen Assistant", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
        val notification = NotificationCompat.Builder(this, channelId)
            .setContentTitle("AI Đọc Màn Hình đang chạy")
            .setContentText("Chạm vào nút nổi để giải và chọn đáp án")
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(101, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(101, notification)
        }
    }

    private fun initScreenMetrics() {
        val metrics = resources.displayMetrics
        screenWidth = metrics.widthPixels
        screenHeight = metrics.heightPixels
        screenDensity = metrics.densityDpi
    }

    private fun setupVirtualDisplay() {
        imageReader = ImageReader.newInstance(screenWidth, screenHeight, PixelFormat.RGBA_8888, 2)
        virtualDisplay = mediaProjection?.createVirtualDisplay(
            "AIScreenCapture",
            screenWidth, screenHeight, screenDensity,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader?.surface, null, null
        )
    }

    private fun createFloatingBubble() {
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager

        floatingButton = Button(this).apply {
            text = "🤖 Giải"
            setBackgroundColor(Color.parseColor("#1A73E8"))
            setTextColor(Color.WHITE)
        }

        val layoutFlag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            layoutFlag,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 50
            y = 300
        }

        floatingButton.setOnTouchListener(object : View.OnTouchListener {
            private var initialX = 0
            private var initialY = 0
            private var initialTouchX = 0f
            private var initialTouchY = 0f
            private var isClick = false

            override fun onTouch(v: View?, event: MotionEvent): Boolean {
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        initialX = params.x
                        initialY = params.y
                        initialTouchX = event.rawX
                        initialTouchY = event.rawY
                        isClick = true
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = (event.rawX - initialTouchX).toInt()
                        val dy = (event.rawY - initialTouchY).toInt()
                        if (abs(dx) > 10 || abs(dy) > 10) {
                            isClick = false
                            params.x = initialX + dx
                            params.y = initialY + dy
                            windowManager.updateViewLayout(floatingButton, params)
                        }
                        return true
                    }
                    MotionEvent.ACTION_UP -> {
                        if (isClick) {
                            captureAndSolve()
                        }
                        return true
                    }
                }
                return false
            }
        })

        windowManager.addView(floatingButton, params)
    }

    private fun captureAndSolve() {
        floatingButton.text = "⏳..."
        floatingButton.isEnabled = false

        serviceScope.launch {
            try {
                floatingButton.visibility = View.INVISIBLE
                delay(120)

                val base64Image = withContext(Dispatchers.IO) { captureScreenToBase64() }
                floatingButton.visibility = View.VISIBLE

                if (base64Image == null) {
                    Toast.makeText(this@FloatingAssistantService, "Lỗi chụp màn hình!", Toast.LENGTH_SHORT).show()
                    return@launch
                }

                val result = withContext(Dispatchers.IO) { askAIForAnswerCoordinate(base64Image) }

                if (result != null) {
                    val (answerText, tapX, tapY) = result
                    Toast.makeText(this@FloatingAssistantService, "Chọn: $answerText", Toast.LENGTH_SHORT).show()
                    AutoClickAccessibilityService.instance?.performClickAt(tapX, tapY)
                } else {
                    Toast.makeText(this@FloatingAssistantService, "AI không tìm thấy đáp án!", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                floatingButton.visibility = View.VISIBLE
                Toast.makeText(this@FloatingAssistantService, "Lỗi: ${e.message}", Toast.LENGTH_LONG).show()
            } finally {
                floatingButton.text = "🤖 Giải"
                floatingButton.isEnabled = true
            }
        }
    }

    private fun captureScreenToBase64(): String? {
        val image = imageReader?.acquireLatestImage() ?: return null
        val planes = image.planes
        val buffer = planes[0].buffer
        val pixelStride = planes[0].pixelStride
        val rowStride = planes[0].rowStride
        val rowPadding = rowStride - pixelStride * screenWidth

        val bitmap = Bitmap.createBitmap(
            screenWidth + rowPadding / pixelStride,
            screenHeight,
            Bitmap.Config.ARGB_8888
        )
        bitmap.copyPixelsFromBuffer(buffer)
        image.close()

        val croppedBitmap = Bitmap.createBitmap(bitmap, 0, 0, screenWidth, screenHeight)
        val outputStream = ByteArrayOutputStream()
        croppedBitmap.compress(Bitmap.CompressFormat.JPEG, 75, outputStream)
        return Base64.encodeToString(outputStream.toByteArray(), Base64.NO_WRAP)
    }

    private fun askAIForAnswerCoordinate(base64Image: String): Triple<String, Float, Float>? {
        val prefs = getSharedPreferences("AI_CONFIG", Context.MODE_PRIVATE)
        val providerIndex = prefs.getInt("PROVIDER_INDEX", 0)
        val apiKey = prefs.getString("API_KEY", "") ?: ""
        val modelName = prefs.getString("MODEL_NAME", "gemini-2.5-flash") ?: "gemini-2.5-flash"
        val customUrl = prefs.getString("CUSTOM_URL", "") ?: ""

        if (apiKey.isEmpty()) throw Exception("Chưa nhập API Key!")

        val systemPrompt = """
            Hãy đọc kỹ câu hỏi và hình ảnh trên màn hình này, xác định đáp án đúng nhất.
            Trả về DUY NHẤT một chuỗi JSON thuần (không bọc markdown ```json) theo cấu trúc:
            {"answer": "nội dung ngắn gọn của đáp án đúng", "box_2d": [ymin, xmin, ymax, xmax]}
            Trong đó box_2d là tọa độ chuẩn hóa từ 0 đến 1000 của vùng nút bấm/chữ chứa đáp án đúng trên màn hình.
        """.trimIndent()

        val rawResponseText: String = when (providerIndex) {
            0 -> callGeminiApi(apiKey, modelName, systemPrompt, base64Image)
            1 -> callOpenAICompatibleApi("https://api.openai.com/v1/chat/completions", apiKey, modelName, systemPrompt, base64Image)
            else -> callOpenAICompatibleApi(customUrl, apiKey, modelName, systemPrompt, base64Image)
        }

        val cleanJson = rawResponseText
            .replace("```json", "")
            .replace("```", "")
            .trim()

        val jsonObj = JSONObject(cleanJson)
        val answerText = jsonObj.optString("answer", "Đáp án đúng")
        val box = jsonObj.getJSONArray("box_2d")

        val ymin = box.getDouble(0)
        val xmin = box.getDouble(1)
        val ymax = box.getDouble(2)
        val xmax = box.getDouble(3)

        val centerX = (((xmin + xmax) / 2.0) / 1000.0 * screenWidth).toFloat()
        val centerY = (((ymin + ymax) / 2.0) / 1000.0 * screenHeight).toFloat()

        return Triple(answerText, centerX, centerY)
    }

    private fun callGeminiApi(apiKey: String, model: String, prompt: String, base64Image: String): String {
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey"

        val payload = JSONObject().apply {
            put("contents", JSONArray().put(JSONObject().apply {
                put("parts", JSONArray().apply {
                    put(JSONObject().put("text", prompt))
                    put(JSONObject().put("inline_data", JSONObject().apply {
                        put("mime_type", "image/jpeg")
                        put("data", base64Image)
                    }))
                })
            }))
        }

        val request = Request.Builder()
            .url(url)
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .build()

        httpClient.newCall(request).execute().use { response ->
            val bodyStr = response.body?.string() ?: throw Exception("Empty Gemini response")
            if (!response.isSuccessful) throw Exception("Gemini API Error: $bodyStr")
            val json = JSONObject(bodyStr)
            return json.getJSONArray("candidates")
                .getJSONObject(0)
                .getJSONObject("content")
                .getJSONArray("parts")
                .getJSONObject(0)
                .getString("text")
        }
    }

    private fun callOpenAICompatibleApi(url: String, apiKey: String, model: String, prompt: String, base64Image: String): String {
        val payload = JSONObject().apply {
            put("model", model)
            put("messages", JSONArray().put(JSONObject().apply {
                put("role", "user")
                put("content", JSONArray().apply {
                    put(JSONObject().put("type", "text").put("text", prompt))
                    put(JSONObject().put("type", "image_url").put("image_url", JSONObject().apply {
                        put("url", "data:image/jpeg;base64,$base64Image")
                    }))
                })
            }))
        }

        val request = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer $apiKey")
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .build()

        httpClient.newCall(request).execute().use { response ->
            val bodyStr = response.body?.string() ?: throw Exception("Empty AI response")
            if (!response.isSuccessful) throw Exception("API Error: $bodyStr")
            val json = JSONObject(bodyStr)
            return json.getJSONArray("choices")
                .getJSONObject(0)
                .getJSONObject("message")
                .getString("content")
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
        if (::floatingButton.isInitialized) {
            try {
                windowManager.removeView(floatingButton)
            } catch (_: Exception) {}
        }
        virtualDisplay?.release()
        imageReader?.close()
        mediaProjection?.stop()
    }
}
