# Round 3 removals for the Redmi 9C panel (pm uninstall -k --user 0; undo: cmd package install-existing <pkg>)
for p in \
 com.android.vending com.mi.android.globalFileexplorer com.android.deskclock com.android.providers.downloads.ui \
 com.android.chrome com.google.android.googlequicksearchbox com.miui.calculator com.android.camera com.miui.gallery \
 com.android.soundrecorder com.miui.screenrecorder com.xiaomi.scanner com.miui.weather2 com.android.thememanager \
 com.google.android.apps.walletnfcrel com.miui.miservice
do printf "app %s: " "$p"; pm uninstall -k --user 0 "$p" 2>&1; done
for p in \
 com.miui.cloudservice com.miui.cloudbackup com.miui.micloudsync com.xiaomi.micloud.sdk com.xiaomi.finddevice \
 com.milink.service com.xiaomi.mi_connect_service com.xiaomi.miplay_client com.xiaomi.upnp \
 com.android.printspooler com.android.bips com.google.android.printservice.recommendation \
 com.miui.hybrid com.miui.hybrid.accessory com.xiaomi.mipicks com.xiaomi.glgm com.xiaomi.discover com.xiaomi.payment \
 com.mipay.wallet.in com.android.providers.partnerbookmarks \
 com.miui.bugreport com.miui.cleaner com.debug.loggerui
do printf "feature %s: " "$p"; pm uninstall -k --user 0 "$p" 2>&1; done
