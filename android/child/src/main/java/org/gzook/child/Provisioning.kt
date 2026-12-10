package org.gzook.child

import android.app.Activity
import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.PersistableBundle
import androidx.core.content.IntentCompat

/** The key in the admin extras of Android's setup QR code that holds the gzook setup code. */
private const val EXTRA_JOIN = "join"

private fun finishSetup(context: Context, intent: Intent) {
    Restrictions.apply(context)
    val extras = IntentCompat.getParcelableExtra(
        intent, DevicePolicyManager.EXTRA_PROVISIONING_ADMIN_EXTRAS_BUNDLE, PersistableBundle::class.java,
    )
    context.app.join(extras?.getString(EXTRA_JOIN))
}

class AdminReceiver : DeviceAdminReceiver() {
    override fun onEnabled(context: Context, intent: Intent) = Restrictions.apply(context)

    /** The end of setup on Android 11 and earlier. Later versions use [PolicyComplianceActivity]. */
    override fun onProfileProvisioningComplete(context: Context, intent: Intent) = finishSetup(context, intent)

    companion object {
        fun component(context: Context) = ComponentName(context, AdminReceiver::class.java)
    }
}

/** Tells the setup wizard that gzook manages the whole phone. */
class ProvisioningModeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(
            RESULT_OK,
            Intent().putExtra(DevicePolicyManager.EXTRA_PROVISIONING_MODE, DevicePolicyManager.PROVISIONING_MODE_FULLY_MANAGED_DEVICE),
        )
        finish()
    }
}

/** The end of setup on Android 12 and later. */
class PolicyComplianceActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        finishSetup(this, intent)
        setResult(RESULT_OK)
        finish()
    }
}
