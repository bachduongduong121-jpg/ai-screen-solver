package com.example.aiscreenassistant

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private lateinit var mediaProjectionManager: MediaProjectionManager

    private val screenCaptureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val serviceIntent = Intent(this, FloatingAssistantService::class.java).apply {
                putExtra("RESULT_CODE", result.resultCode)
                putExtra("DATA", result.data)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(serviceIntent)
            } else {
                startService(serviceIntent)
            }
            Toast.makeText(this, "Đã bật bong bóng AI!", Toast.LENGTH_SHORT).show()
            moveTaskToBack(true)
        } else {
            Toast.makeText(this, "Cần cấp quyền quay màn hình để AI đọc nội dung!", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val scrollView = ScrollView(this)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 64, 48, 48)
        }

        val prefs = getSharedPreferences("AI_CONFIG", Context.MODE_PRIVATE)

        val titleText = TextView(this).apply {
            text = "Cấu hình AI Đọc Màn Hình"
            textSize = 22f
            setPadding(0, 0, 0, 32)
        }

        val spinnerProvider = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                listOf("Gemini (Google)", "ChatGPT (OpenAI)", "AI Khác (Custom Endpoint)")
            )
            setSelection(prefs.getInt("PROVIDER_INDEX", 0))
        }

        val etApiKey = EditText(this).apply {
            hint = "Nhập API Key của bạn..."
            setText(prefs.getString("API_KEY", ""))
        }

        val etModel = EditText(this).apply {
            hint = "Tên Model (VD: gemini-2.5-flash hoặc gpt-4o)"
            setText(prefs.getString("MODEL_NAME", "gemini-2.5-flash"))
        }

        val etCustomUrl = EditText(this).apply {
            hint = "Custom Endpoint URL (Chỉ dùng khi chọn AI Khác)"
            setText(prefs.getString("CUSTOM_URL", "https://openrouter.ai/api/v1/chat/completions"))
        }

        val btnSave = Button(this).apply {
            text = "1. Lưu cấu hình AI"
            setOnClickListener {
                prefs.edit()
                    .putInt("PROVIDER_INDEX", spinnerProvider.selectedItemPosition)
                    .putString("API_KEY", etApiKey.text.toString().trim())
                    .putString("MODEL_NAME", etModel.text.toString().trim())
                    .putString("CUSTOM_URL", etCustomUrl.text.toString().trim())
                    .apply()
                Toast.makeText(this@MainActivity, "Đã lưu cấu hình!", Toast.LENGTH_SHORT).show()
            }
        }

        val btnOverlayPerm = Button(this).apply {
            text = "2. Cấp quyền Hiển thị trên ứng dụng khác"
            setOnClickListener {
                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    val intent = Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")
                    )
                    startActivity(intent)
                } else {
                    Toast.makeText(this@MainActivity, "Đã có quyền cửa sổ nổi!", Toast.LENGTH_SHORT).show()
                }
            }
        }

        val btnAccessPerm = Button(this).apply {
            text = "3. Bật quyền Trợ năng (Tự động chọn đáp án)"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
        }

        val btnStart = Button(this).apply {
            text = "4. Khởi chạy Cửa sổ nổi AI"
            setOnClickListener {
                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    Toast.makeText(this@MainActivity, "Vui lòng bật bước 2 trước!", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                if (AutoClickAccessibilityService.instance == null) {
                    Toast.makeText(this@MainActivity, "Vui lòng bật bước 3 trước!", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                mediaProjectionManager =
                    getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                screenCaptureLauncher.launch(mediaProjectionManager.createScreenCaptureIntent())
            }
        }

        val btnStop = Button(this).apply {
            text = "Tắt Cửa sổ nổi AI"
            setOnClickListener {
                stopService(Intent(this@MainActivity, FloatingAssistantService::class.java))
                Toast.makeText(this@MainActivity, "Đã tắt bong bóng AI", Toast.LENGTH_SHORT).show()
            }
        }

        layout.addView(titleText)
        layout.addView(TextView(this).apply { text = "Chọn nền tảng AI:"; textSize = 15f })
        layout.addView(spinnerProvider)
        layout.addView(etApiKey)
        layout.addView(etModel)
        layout.addView(etCustomUrl)
        layout.addView(btnSave)
        layout.addView(btnOverlayPerm)
        layout.addView(btnAccessPerm)
        layout.addView(btnStart)
        layout.addView(btnStop)

        scrollView.addView(layout)
        setContentView(scrollView)
    }
}
