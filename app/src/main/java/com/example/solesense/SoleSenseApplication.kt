package com.example.solesense

import android.app.Application
import android.content.pm.ApplicationInfo
import android.util.Log
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.SvgDecoder
import com.example.solesense.push.PushNotificationHelper
import com.example.solesense.utils.DatabaseSeeder
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.AppCheckProviderFactory
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.playintegrity.PlayIntegrityAppCheckProviderFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class SoleSenseApplication : Application(), ImageLoaderFactory {
    override fun onCreate() {
        super.onCreate()

        // Khởi tạo Firebase & Firebase App Check bảo vệ hạn mức Firebase AI Logic (Gemini)
        initFirebaseAppCheck()

        // Khởi tạo toàn bộ 7 NotificationChannel theo 3 tác nhân (User / Support / Admin)
        PushNotificationHelper.createNotificationChannels(this)

        // Tự động kiểm tra phiên bản và đồng bộ danh mục, voucher phong phú lên Firestore
        CoroutineScope(Dispatchers.IO).launch {
            try {
                DatabaseSeeder().ensureRichCatalogSeeded()
            } catch (e: Exception) {
                Log.e(TAG, "Seeder error: ${e.message}")
            }
        }
    }

    private fun initFirebaseAppCheck() {
        try {
            FirebaseApp.initializeApp(this)
            val firebaseAppCheck = FirebaseAppCheck.getInstance()
            val isDebuggable = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
            val providerFactory: AppCheckProviderFactory = if (isDebuggable) {
                try {
                    val debugFactoryClass = Class.forName(
                        "com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory"
                    )
                    debugFactoryClass.getMethod("getInstance").invoke(null) as AppCheckProviderFactory
                } catch (e: Exception) {
                    Log.w(TAG, "DebugAppCheckProviderFactory không khả dụng, chuyển sang PlayIntegrity: ${e.message}")
                    PlayIntegrityAppCheckProviderFactory.getInstance()
                }
            } else {
                PlayIntegrityAppCheckProviderFactory.getInstance()
            }
            firebaseAppCheck.installAppCheckProviderFactory(providerFactory)
            Log.d(TAG, "Đã khởi tạo FirebaseAppCheck (debug=$isDebuggable)")
        } catch (e: Exception) {
            Log.w(TAG, "Không thể khởi tạo FirebaseAppCheck: ${e.message}")
        }
    }

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .components {
                add(SvgDecoder.Factory()) // Đăng ký bộ giải mã SVG
            }
            .build()
    }

    companion object {
        private const val TAG = "SoleSenseApplication"
    }
}
