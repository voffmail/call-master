package space.csky.callmaster

import android.app.Application
import space.csky.callmaster.service.Notifications

class CallMasterApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Notifications.createChannels(this)
    }
}
