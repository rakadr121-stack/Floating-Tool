package com.example.floatingtools

import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle

/** Activity transparan yang hanya meminta izin tangkap layar, lalu meneruskan hasilnya ke service. */
class ScanActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val mpm = getSystemService(MediaProjectionManager::class.java)
        startActivityForResult(mpm.createScreenCaptureIntent(), 1)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val i = Intent(this, FloatingService::class.java)
        if (resultCode == RESULT_OK && data != null) {
            i.action = FloatingService.ACTION_SCAN_RESULT
            i.putExtra("code", resultCode)
            i.putExtra("data", data)
        } else {
            i.action = FloatingService.ACTION_SCAN_CANCEL
        }
        startService(i)
        finish()
    }
}
