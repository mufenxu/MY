package cn.pxyb.mycontrol

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/**
 * 快捷磁贴共用实现：点击后折叠面板并打开应用内深链目标。
 *
 * 与 DeviceControlTileService 不同，这类磁贴不展示实时状态，只作为高频入口；
 * 若目标需要登录，应用外壳会按既有会话流程处理。
 */
abstract class DeepLinkTileService : TileService() {
    protected abstract val tileIconRes: Int
    protected abstract val tileLabelRes: Int
    protected abstract val destination: String
    protected abstract val requestCode: Int

    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            icon = Icon.createWithResource(this@DeepLinkTileService, tileIconRes)
            label = getString(tileLabelRes)
            state = Tile.STATE_INACTIVE
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                subtitle = getString(R.string.tile_quick_action_hint)
            }
            updateTile()
        }
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        super.onClick()
        val intent = DeepLinks.openIntent(applicationContext, destination = destination).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
        }
        unlockAndRun {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val pendingIntent = PendingIntent.getActivity(
                    this@DeepLinkTileService,
                    requestCode,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                startActivityAndCollapse(pendingIntent)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(intent)
            }
        }
    }
}

/** 快速记一笔：直接打开记账录入弹窗。 */
class ExpenseRecordTileService : DeepLinkTileService() {
    override val tileIconRes get() = R.drawable.ic_qs_tile_expense_record
    override val tileLabelRes get() = R.string.tile_expense_record
    override val destination get() = DeepLinks.DESTINATION_EXPENSE_RECORD
    override val requestCode get() = 63002
}

/** 图书馆座位：打开我的座位预约。 */
class LibrarySeatTileService : DeepLinkTileService() {
    override val tileIconRes get() = R.drawable.ic_qs_tile_library_seat
    override val tileLabelRes get() = R.string.tile_library_seat
    override val destination get() = DeepLinks.DESTINATION_LIBRARY_SEAT
    override val requestCode get() = 63003
}
