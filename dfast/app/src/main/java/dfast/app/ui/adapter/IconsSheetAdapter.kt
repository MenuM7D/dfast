package dfast.app.ui.adapter

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dfast.app.R
import dfast.app.databinding.AppIconItemBinding
import dfast.app.ui.more.settings.SettingHost
import dfast.app.util.ThemeUtil

class IconsSheetAdapter(val host: SettingHost) : RecyclerView.Adapter<IconsSheetAdapter.IconsSheetViewHolder>() {

    class IconsSheetViewHolder(
        val binding: AppIconItemBinding
    ) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): IconsSheetViewHolder {
        val binding = AppIconItemBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return IconsSheetViewHolder(binding)
    }

    override fun getItemCount() = ThemeUtil.availableIcons.size

    override fun onBindViewHolder(holder: IconsSheetViewHolder, position: Int) {
        val appIcon = ThemeUtil.availableIcons[position]
        holder.binding.apply {
            iconIV.setImageResource(appIcon.iconResource)
            iconName.text = root.context.getString(appIcon.nameResource)
            root.setOnClickListener {
                val preferences = androidx.preference.PreferenceManager.getDefaultSharedPreferences(host.getHostContext())
                preferences.edit().putString("dfast_icon", appIcon.activityAlias).commit() // written to disk BEFORE any package change: the app can be closed by it, and the saved choice must survive that
                val theme = preferences.getString("dfast_theme", "System")!!
                ThemeUtil.updateAppIcon(host.getHostContext(), theme,appIcon.activityAlias)
                host.refreshUI()
                // The launcher may keep showing the old icon until the app is restarted, so ask for a restart (the choice is already saved and applied either way).
                val act = host.getHostContext()
                MaterialAlertDialogBuilder(act)
                    .setTitle(act.getString(R.string.app_icon_change))
                    .apply { if (preferences.getBoolean("developer_mode", false)) setMessage(ThemeUtil.iconReadback(act)) } // Developer mode: what the system says is enabled right now
                    .setNegativeButton(act.getString(R.string.cancel), null)
                    .setPositiveButton(act.getString(R.string.restart)) { _, _ -> ThemeUtil.restartIntoIcon(act, appIcon.activityAlias) }
                    .show()
            }
        }
    }
}