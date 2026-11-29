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
                // Nothing is changed by the tap itself. The choice is saved and applied only together with the restart the user confirms; Cancel leaves everything as it was.
                val act = host.getHostContext()
                MaterialAlertDialogBuilder(act)
                    .setTitle(act.getString(R.string.app_icon_change_later))
                    .apply { if (preferences.getBoolean("developer_mode", false)) setMessage(ThemeUtil.iconReadback(act)) } // Developer mode: what the system says is enabled right now
                    .setNegativeButton(act.getString(R.string.cancel), null)
                    .setPositiveButton(act.getString(R.string.restart)) { _, _ ->
                        preferences.edit().putString("dfast_icon", appIcon.activityAlias).commit() // written to disk before the package change
                        ThemeUtil.applyIconAndRestart(act, appIcon.activityAlias)
                    }
                    .show()
            }
        }
    }
}