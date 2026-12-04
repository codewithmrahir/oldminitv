package com.mtv.minitv

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy

class ChannelAdapter(
    private val channelList: List<Channel>,
    private val onChannelClick: (Int, Channel) -> Unit
) : RecyclerView.Adapter<ChannelAdapter.ChannelViewHolder>() {

    private var selectedPosition = -1

    class ChannelViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val ivLogo: ImageView = view.findViewById(R.id.ivChannelLogo)
        val tvName: TextView = view.findViewById(R.id.tvChannelName)
        val rootLayout: LinearLayout = view.findViewById(R.id.cardChannel)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ChannelViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_channel, parent, false)
        return ChannelViewHolder(view)
    }

    override fun onBindViewHolder(holder: ChannelViewHolder, position: Int) {
        val channel = channelList[position]
        holder.tvName.text = channel.name

        // Active selection highlight
        holder.rootLayout.isActivated = (position == selectedPosition)

        // --- Hybrid Loading Logic (Offline + Online) ---
        if (channel.logoResId != 0) {
            holder.ivLogo.setImageResource(channel.logoResId)
        }
        // 2. Agar online logo URL diya hai
        else {
            val logoUrl = channel.logoUrl.ifEmpty { channel.logo }
            if (logoUrl.isNotEmpty()) {
                Glide.with(holder.itemView.context)
                    .load(logoUrl)
                    .placeholder(android.R.drawable.ic_menu_gallery)
                    .error(android.R.drawable.ic_menu_report_image)
                    .diskCacheStrategy(DiskCacheStrategy.ALL)
                    .dontAnimate()
                    .into(holder.ivLogo)
            } else {
                holder.ivLogo.setImageResource(android.R.drawable.ic_menu_gallery)
            }
        }

        // TV Remote Focus Zoom
        holder.itemView.setOnFocusChangeListener { view, hasFocus ->
            if (hasFocus) {
                view.animate().scaleX(1.08f).scaleY(1.08f).setDuration(150).start()
            } else {
                view.animate().scaleX(1.0f).scaleY(1.0f).setDuration(150).start()
            }
        }

        holder.itemView.setOnClickListener {
            val previousSelected = selectedPosition
            selectedPosition = holder.adapterPosition
            if (previousSelected != -1) notifyItemChanged(previousSelected)
            notifyItemChanged(selectedPosition)

            onChannelClick(position, channel)
        }
    }

    override fun getItemCount(): Int = channelList.size

    fun setSelected(position: Int) {
        selectedPosition = position
        notifyDataSetChanged()
    }
}