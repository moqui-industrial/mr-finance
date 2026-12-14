  // Finance uses the shared mobile shell without its call setup.
  internal fun askForCallsOnce() = Unit

  private var networkDialog: android.app.AlertDialog? = null

  private fun checkFinanceNetwork() {
    if (checkSelfPermission(Manifest.permission.INTERNET) == PackageManager.PERMISSION_GRANTED) {
      networkDialog?.dismiss()
      return
    }
    if (isFinishing || isDestroyed || networkDialog?.isShowing == true) return
    networkDialog = ObscuredTouches.show(
      android.app.AlertDialog.Builder(this)
        .setTitle("Allow network access")
        .setMessage("Android has blocked network access for Mr. Finance. Open Permissions, choose Network, then tap Allow. Return here to sign in.")
        .setPositiveButton("Open app settings") { _, _ ->
          val settings = android.content.Intent(
            android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            android.net.Uri.fromParts("package", packageName, null)
          )
          try {
            startActivity(settings)
          } catch (_: android.content.ActivityNotFoundException) {
            android.widget.Toast.makeText(this, "Open Settings → Apps → Mr. Finance → Permissions", android.widget.Toast.LENGTH_LONG).show()
          }
        }
        .setNegativeButton("Cancel", null)
    )
  }
