package com.example.lumiscan.ui.dialog

import android.os.SystemClock
import android.util.Log
import androidx.fragment.app.FragmentActivity
import com.example.lumiscan.data.remote.dto.ActivityPopupDto
import com.example.lumiscan.data.repository.ActivityPopupRepository
import kotlinx.coroutines.delay

/**
 * 分享/导出链路统一复用的活动弹窗辅助逻辑。
 * 这里只收敛公共判断和展示时机，页面自己的业务流程仍保留在各自 Activity 内。
 */
object ShareActivityPopupHelper {

    private const val TAG = "ShareActivityPopup"

    @JvmStatic
    fun findEligiblePopup(popups: List<ActivityPopupDto.PopupItem>): ActivityPopupDto.PopupItem? {
        val popup = popups.firstOrNull()
        Log.d(
            TAG,
            "yyy findEligiblePopup: total=${popups.size}, selected=${popup?.id}, ids=${popups.joinToString { it.id.toString() }}"
        )
        return popup
    }

    @JvmStatic
    suspend fun awaitEarliestShowTime(earliestShowTime: Long) {
        val remainingDelay = earliestShowTime - SystemClock.elapsedRealtime()
        Log.d(TAG, "yyy awaitEarliestShowTime: remainingDelay=${remainingDelay.coerceAtLeast(0)}")
        if (remainingDelay > 0) {
            delay(remainingDelay)
        }
    }

    @JvmStatic
    fun showSharePopup(
        activity: FragmentActivity,
        popup: ActivityPopupDto.PopupItem,
        repository: ActivityPopupRepository
    ) {
        if (activity.isFinishing || activity.isDestroyed) {
            Log.d(TAG, "yyy showSharePopup skipped: activity finishing/destroyed, popupId=${popup.id}")
            return
        }
        if (activity.supportFragmentManager.findFragmentByTag(ActivityPopupDialog.TAG) != null) {
            Log.d(TAG, "yyy showSharePopup skipped: dialog already exists, popupId=${popup.id}")
            return
        }

        Log.d(
            TAG,
            "yyy showSharePopup: activity=${activity.javaClass.simpleName}, popupId=${popup.id}, targetUser=${popup.targetUser}, position=${popup.position}, showFrequency=${popup.showFrequency}"
        )

        ActivityPopupDialog.newInstance(popup, repository, ActivityPopupRepository.POSITION_SHARE)
            .show(activity.supportFragmentManager, ActivityPopupDialog.TAG)
    }
}
