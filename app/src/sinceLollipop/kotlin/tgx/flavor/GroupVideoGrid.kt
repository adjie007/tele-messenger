@file:JvmName("Flavor")
@file:JvmMultifileClass

package tgx.flavor

import android.content.Context
import android.view.View
import android.view.ViewGroup
import org.telegram.messenger.voip.VideoCapturerDevice
import org.thunderdog.challegram.service.GroupCallService
import org.webrtc.VideoFrame
import org.webrtc.VideoSink
import kotlin.math.ceil

/** Lives as long as the call, while the views come and go with the screen */
private class ProxySink : VideoSink {
  @Volatile
  var target: VideoSink? = null

  override fun onFrame(frame: VideoFrame) {
    target?.onFrame(frame)
  }
}

private val groupSinks = HashMap<String, ProxySink>()

private fun proxySink(key: String): ProxySink = groupSinks.getOrPut(key) { ProxySink() }

fun getGroupVideoSink(endpointId: String): Any? = proxySink(endpointId)

fun clearGroupVideoSinks() {
  groupSinks.values.forEach { it.target = null }
  groupSinks.clear()
  VideoCapturerDevice.localSink = null
}

/** Videos in up to two columns */
private class GroupVideoGrid(context: Context) : ViewGroup(context) {
  private val tiles = LinkedHashMap<String, VideoTextureView>()

  fun update(keys: Array<String>) {
    val removed = tiles.keys.filter { it !in keys }
    for (key in removed) {
      val view = tiles.remove(key) ?: continue
      detach(key, view)
      removeView(view)
    }
    for (key in keys) {
      val view = tiles.getOrPut(key) {
        VideoTextureView(context, "GroupVideo").also { addView(it) }
      }
      if (key == GroupCallService.SELF_VIDEO) {
        view.setMirror(VideoCapturerDevice.isFront)
        VideoCapturerDevice.localSink = view
        VideoCapturerDevice.onCameraSwitched = { isFront -> view.setMirror(isFront) }
      } else {
        proxySink(key).target = view
      }
    }
  }

  private fun detach(key: String, view: VideoTextureView) {
    if (key == GroupCallService.SELF_VIDEO) {
      if (VideoCapturerDevice.localSink === view) {
        VideoCapturerDevice.localSink = null
        VideoCapturerDevice.onCameraSwitched = null
      }
    } else if (groupSinks[key]?.target === view) {
      groupSinks[key]?.target = null
    }
  }

  override fun onDetachedFromWindow() {
    tiles.forEach { (key, view) -> detach(key, view) }
    super.onDetachedFromWindow()
  }

  override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
    val width = MeasureSpec.getSize(widthMeasureSpec)
    val height = MeasureSpec.getSize(heightMeasureSpec)
    setMeasuredDimension(width, height)
    if (childCount == 0) return
    val columns = if (childCount > 1) 2 else 1
    val rows = ceil(childCount / columns.toDouble()).toInt()
    for (i in 0 until childCount) {
      getChildAt(i).measure(
        MeasureSpec.makeMeasureSpec(width / columns, MeasureSpec.EXACTLY),
        MeasureSpec.makeMeasureSpec(height / rows, MeasureSpec.EXACTLY)
      )
    }
  }

  override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
    val columns = if (childCount > 1) 2 else 1
    for (i in 0 until childCount) {
      val child = getChildAt(i)
      val left = (i % columns) * child.measuredWidth
      val top = (i / columns) * child.measuredHeight
      child.layout(left, top, left + child.measuredWidth, top + child.measuredHeight)
    }
  }
}

fun createGroupVideoGrid(context: Context): View? = GroupVideoGrid(context)

fun updateGroupVideoGrid(view: View, keys: Array<String>) {
  (view as GroupVideoGrid).update(keys)
}
