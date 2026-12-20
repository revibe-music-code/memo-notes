package com.hyo.memo

import android.app.Application
import com.hyo.memo.data.AttachStore
import com.hyo.memo.data.MemoDb
import com.hyo.memo.reminders.ReminderScheduler

class MemoApp : Application() {
    val db by lazy { MemoDb.get(this) }

    override fun onCreate() {
        super.onCreate()
        AttachStore.clearPreviews(this)
        ReminderScheduler.ensureChannel(this)
    }
}
