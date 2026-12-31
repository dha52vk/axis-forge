package com.dha.axisforge.ui.main

import android.content.Context
import android.graphics.drawable.Drawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.LinearSmoothScroller
import androidx.recyclerview.widget.RecyclerView
import com.dha.axisforge.R
import com.dha.axisforge.model.AppPreferences
import com.dha.axisforge.model.GameEntry

internal class CenterSmoothScroller(context: Context) : LinearSmoothScroller(context) {
    override fun calculateDtToFit(
        viewStart: Int,
        viewEnd: Int,
        boxStart: Int,
        boxEnd: Int,
        snapPreference: Int
    ): Int = (boxStart + (boxEnd - boxStart) / 2) - (viewStart + (viewEnd - viewStart) / 2)
}

internal class PortraitGameAdapter(
    private val context: Context,
    private val games: List<GameEntry>,
    private val loadAppIcon: (String) -> Drawable?,
    private val onLaunch: (GameEntry) -> Unit,
    private val onMappings: (String) -> Unit,
    private val onGraphics: (GameEntry) -> Unit,
    private val onLaunchOptions: (String) -> Unit,
    private val onRemove: (GameEntry) -> Unit
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_game_card, parent, false)
        return object : RecyclerView.ViewHolder(view) {}
    }

    override fun getItemCount(): Int = games.size

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val entry = games[position]
        val v = holder.itemView
        val active = AppPreferences.getActiveSlot(context, entry.packageName)
        val count = AppPreferences.getSlotCount(context, entry.packageName)
        val slotName = AppPreferences.getSlotName(context, entry.packageName, active)

        v.findViewById<ImageView>(R.id.appIcon).setImageDrawable(loadAppIcon(entry.packageName))
        v.findViewById<TextView>(R.id.appName).text = entry.label
        v.findViewById<TextView>(R.id.appMeta).text = "$slotName ($count)"

        v.findViewById<View>(R.id.launchButton).setOnClickListener { onLaunch(entry) }
        v.findViewById<View>(R.id.btnMappings).setOnClickListener { onMappings(entry.packageName) }
        v.findViewById<View>(R.id.btnGraphics).setOnClickListener { onGraphics(entry) }
        v.findViewById<View>(R.id.btnLaunchOptions).setOnClickListener { onLaunchOptions(entry.packageName) }
        v.findViewById<View>(R.id.removeButton).setOnClickListener { onRemove(entry) }
    }
}

internal class CarouselGameAdapter(
    private val games: List<GameEntry>,
    private val loadAppIcon: (String) -> Drawable?,
    private val onItemClick: (Int, GameEntry) -> Unit
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_game_carousel, parent, false)
        return object : RecyclerView.ViewHolder(view) {}
    }

    override fun getItemCount(): Int = games.size

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val entry = games[position]
        val v = holder.itemView
        v.findViewById<ImageView>(R.id.carouselAppIcon).setImageDrawable(loadAppIcon(entry.packageName))
        v.setOnClickListener { onItemClick(position, entry) }
    }
}
