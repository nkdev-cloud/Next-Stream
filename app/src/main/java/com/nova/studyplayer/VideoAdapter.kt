package com.nova.studyplayer

import android.annotation.SuppressLint
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import android.view.ViewOutlineProvider

fun fmtTime(totalSec: Int): String {
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

class VideoAdapter(
    private val onClick: (Int) -> Unit,
    private val onMenu: (Int, View) -> Unit,
    private val onDragStart: (RecyclerView.ViewHolder) -> Unit,
    val onMoved: () -> Unit
) : RecyclerView.Adapter<VideoAdapter.VH>() {

    private var items: MutableList<Video> = mutableListOf()
    var currentId: String? = null

    @SuppressLint("NotifyDataSetChanged")
    fun submit(list: MutableList<Video>) {
        items = list
        notifyDataSetChanged()
    }

    fun move(from: Int, to: Int) {
        if (from < 0 || to < 0 || from >= items.size || to >= items.size) return
        items.add(to, items.removeAt(from))
        notifyItemMoved(from, to)
    }

    fun changed(index: Int) {
        if (index in items.indices) notifyItemChanged(index)
    }

    override fun getItemCount() = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_video, parent, false)
        return VH(v)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onBindViewHolder(h: VH, position: Int) {
        val v = items[position]
        val playing = v.id == currentId

        h.title.text = v.title
        h.title.setTextColor(h.itemView.context.getColor(if (playing) R.color.primary else R.color.text1))
        h.root.setBackgroundResource(if (playing) R.drawable.bg_item_active else R.drawable.bg_item)
        h.thumb.clipToOutline = true
        h.thumb.outlineProvider = ViewOutlineProvider.BACKGROUND
        if (v.id.startsWith(MainActivity.LOCAL_PREFIX)) {
            ThumbLoader.loadLocal(h.thumb, v.id.removePrefix(MainActivity.LOCAL_PREFIX))
        } else {
            ThumbLoader.load(h.thumb, "https://i.ytimg.com/vi/${v.id}/mqdefault.jpg")
        }

        val status = when {
            playing -> "▶ Now playing"
            v.watched -> "✓ Watched"
            v.position > 5 -> "Resume from " + fmtTime(v.position)
            else -> "Not watched"
        }
        h.meta.text = "Class ${position + 1}  ·  $status"

        h.itemView.setOnClickListener {
            val p = h.bindingAdapterPosition
            if (p != RecyclerView.NO_POSITION) onClick(p)
        }
        h.menu.setOnClickListener {
            val p = h.bindingAdapterPosition
            if (p != RecyclerView.NO_POSITION) onMenu(p, h.menu)
        }
        h.handle.setOnTouchListener { _, e ->
            if (e.actionMasked == MotionEvent.ACTION_DOWN) onDragStart(h)
            false
        }
    }

    class VH(view: View) : RecyclerView.ViewHolder(view) {
        val root: View = view.findViewById(R.id.itemRoot)
        val thumb: ImageView = view.findViewById(R.id.thumb)
        val title: TextView = view.findViewById(R.id.tvTitle)
        val meta: TextView = view.findViewById(R.id.tvMeta)
        val menu: ImageButton = view.findViewById(R.id.btnItemMenu)
        val handle: ImageView = view.findViewById(R.id.dragHandle)
    }
}
