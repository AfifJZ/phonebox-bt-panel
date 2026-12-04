package panel.btbridge;

import android.app.admin.DeviceAdminReceiver;

/** Device admin component; made device owner with: adb shell dpm set-device-owner panel.btbridge/.AdminReceiver */
public class AdminReceiver extends DeviceAdminReceiver { }
