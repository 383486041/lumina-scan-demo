package com.pianolog.midi;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.os.Bundle;
import android.widget.Toast;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

/**
 * OTG 设备监听&连接
 * 适配Android M-
 * 检查 SDK > M && hasSystemFeature(MIDI) 禁用此 Activity
 *
 * @author liben
 * @date 11/30/20
 */
public class DeviceMonitorActivity extends AppCompatActivity {

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Intent intent = getIntent();
        if (intent == null) {
            Toast.makeText(this, "无设备信息", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        UsbDevice device = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE);
        if (device == null) {
            Toast.makeText(this, "获取设备信息失败", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        MidiSupportUnderM.notifyRefresh();
        finish();
    }

    /**
     * 设置此Activity启用状态
     */
    public static void setEnabled(Context context, boolean enable) {
        PackageManager pm = context.getPackageManager();
        ComponentName component = new ComponentName(
                context.getPackageName(),
                DeviceMonitorActivity.class.getName()
        );
        int newState = enable ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                : PackageManager.COMPONENT_ENABLED_STATE_DISABLED;
        if (pm.getComponentEnabledSetting(component) != newState) {
            pm.setComponentEnabledSetting(component,
                    newState,
                    PackageManager.DONT_KILL_APP
            );
        }
    }
}
