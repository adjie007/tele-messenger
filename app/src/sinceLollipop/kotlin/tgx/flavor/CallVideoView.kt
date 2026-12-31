package tgx.flavor

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.SurfaceTexture
import android.view.Gravity
import android.view.MotionEvent
import android.view.TextureView
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import org.telegram.messenger.voip.VideoCapturerDevice
import org.thunderdog.challegram.tool.Screen
import org.thunderdog.challegram.voip.CallVideo
import org.webrtc.EglBase
import org.webrtc.EglRenderer
import org.webrtc.GlRectDrawer
import org.webrtc.ThreadUtils
import org.webrtc.VideoFrame
import org.webrtc.VideoSink
import java.util.concurrent.CountDownLatch
import kotlin.math.abs

/** TextureView, unlike SurfaceView, follows the animations of the screen of the call */
internal class VideoTextureView(context: Context, name: String) :
  TextureView(context), TextureView.SurfaceTextureListener, VideoSink {
  private val renderer = EglRenderer(name)
  private var isInitialized = false

  init {
    surfaceTextureListener = this
  }

  fun setMirror(mirror: Boolean) = renderer.setMirror(mirror)

  override fun onFrame(frame: VideoFrame) = renderer.onFrame(frame)

  override fun onAttachedToWindow() {
    super.onAttachedToWindow()
    if (!isInitialized) {
      renderer.init(VideoCapturerDevice.eglBase.eglBaseContext, EglBase.CONFIG_PLAIN, GlRectDrawer())
      isInitialized = true
    }
  }

  override fun onDetachedFromWindow() {
    super.onDetachedFromWindow()
    if (isInitialized) {
      renderer.release()
      isInitialized = false
    }
  }

  override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
    renderer.createEglSurface(surface)
    renderer.setLayoutAspectRatio(width.toFloat() / height.coerceAtLeast(1))
  }

  override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
    renderer.setLayoutAspectRatio(width.toFloat() / height.coerceAtLeast(1))
  }

  override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
    val latch = CountDownLatch(1)
    renderer.releaseEglSurface { latch.countDown() }
    ThreadUtils.awaitUninterruptibly(latch)
    return true
  }

  override fun onSurfaceTextureUpdated(surface: SurfaceTexture) { }
}

/** Video of the other party on the whole screen, and the own camera in a corner */
class CallVideoView(context: Context) : FrameLayout(context), CallVideo.Listener {
  private val remoteView = VideoTextureView(context, "CallRemoteVideo")
  private val localView = VideoTextureView(context, "CallLocalVideo")

  private var wasCompact = false

  private fun localParams(isCompact: Boolean): LayoutParams =
    if (isCompact) {
      LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    } else {
      val horizontal = if (isLocalOnLeft) Gravity.LEFT else Gravity.RIGHT
      val vertical = if (isLocalOnTop) Gravity.TOP else Gravity.BOTTOM
      LayoutParams(Screen.dp(100f), Screen.dp(150f), horizontal or vertical).apply {
        leftMargin = Screen.dp(16f)
        rightMargin = Screen.dp(16f)
        // Below the name and the state of the call, above its buttons
        topMargin = Screen.getStatusBarHeight() + Screen.dp(150f)
        bottomMargin = Screen.dp(170f)
      }
    }

  init {
    addView(remoteView, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    addView(localView, localParams(false))
    setBackgroundColor(Color.TRANSPARENT)
    remoteView.visibility = View.INVISIBLE
    localView.visibility = View.INVISIBLE
    enableDragging()
  }

  /** The own video follows the finger, and settles in the nearest corner */
  @SuppressLint("ClickableViewAccessibility")
  private fun enableDragging() {
    val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    var startX = 0f
    var startY = 0f
    var isDragging = false
    localView.setOnTouchListener { view, event ->
      if (wasCompact) {
        return@setOnTouchListener false
      }
      when (event.actionMasked) {
        MotionEvent.ACTION_DOWN -> {
          // A drag down would otherwise close the screen of the call
          view.parent?.requestDisallowInterceptTouchEvent(true)
          view.animate().cancel()
          startX = event.rawX - view.translationX
          startY = event.rawY - view.translationY
          isDragging = false
        }
        MotionEvent.ACTION_MOVE -> {
          val dx = event.rawX - startX
          val dy = event.rawY - startY
          isDragging = isDragging || abs(dx) > touchSlop || abs(dy) > touchSlop
          if (isDragging) {
            view.translationX = dx.coerceIn(-view.left.toFloat(), (width - view.right).toFloat().coerceAtLeast(-view.left.toFloat()))
            view.translationY = dy.coerceIn(-view.top.toFloat(), (height - view.bottom).toFloat().coerceAtLeast(-view.top.toFloat()))
          }
        }
        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
          view.parent?.requestDisallowInterceptTouchEvent(false)
          if (isDragging) {
            settle()
          } else if (event.actionMasked == MotionEvent.ACTION_UP) {
            performClick()
          }
        }
      }
      true
    }
  }

  private fun settle() {
    val x = localView.x
    val y = localView.y
    isLocalOnLeft = x + localView.width / 2f < width / 2f
    isLocalOnTop = y + localView.height / 2f < height / 2f
    val params = localParams(false)
    localView.layoutParams = params
    val newLeft = if (isLocalOnLeft) params.leftMargin else width - params.rightMargin - params.width
    val newTop = if (isLocalOnTop) params.topMargin else height - params.bottomMargin - params.height
    localView.translationX = x - newLeft
    localView.translationY = y - newTop
    localView.animate().translationX(0f).translationY(0f).setDuration(180L).start()
  }

  override fun onAttachedToWindow() {
    super.onAttachedToWindow()
    remoteTarget = remoteView
    VideoCapturerDevice.localSink = localView
    VideoCapturerDevice.onCameraSwitched = { isFront -> localView.setMirror(isFront) }
    localView.setMirror(VideoCapturerDevice.isFront)
    CallVideo.setListener(this)
    CallVideo.setViewVisible(windowVisibility == View.VISIBLE)
  }

  override fun onDetachedFromWindow() {
    // Another screen of the call may have taken over already
    if (remoteTarget === remoteView) {
      remoteTarget = null
      VideoCapturerDevice.localSink = null
      VideoCapturerDevice.onCameraSwitched = null
      CallVideo.setListener(null)
      CallVideo.setViewVisible(false)
    }
    super.onDetachedFromWindow()
  }

  override fun onWindowVisibilityChanged(visibility: Int) {
    super.onWindowVisibilityChanged(visibility)
    if (remoteTarget === remoteView) {
      CallVideo.setViewVisible(visibility == View.VISIBLE)
    }
  }

  override fun onCallVideoChanged() {
    remoteView.visibility = if (CallVideo.isRemoteActive()) View.VISIBLE else View.INVISIBLE
    // In the small window only one video fits: the other party, or else the own camera
    val isCompact = CallVideo.isCompact()
    val isLocalVisible = CallVideo.isCameraOn() && !(isCompact && CallVideo.isRemoteActive())
    localView.visibility = if (isLocalVisible) View.VISIBLE else View.INVISIBLE
    if (wasCompact != isCompact) {
      wasCompact = isCompact
      localView.animate().cancel()
      localView.translationX = 0f
      localView.translationY = 0f
      localView.layoutParams = localParams(isCompact)
    }
    // A new camera starts with the front one
    if (CallVideo.isCameraOn()) {
      localView.setMirror(VideoCapturerDevice.isFront)
    }
    // Without video, taps go to what is under this view
    isClickable = CallVideo.isRemoteActive() || CallVideo.isCameraOn()
    keepScreenOn = CallVideo.isRemoteActive() || CallVideo.isCameraOn() || CallVideo.isScreenSharing()
    (tag as? Runnable)?.run()
  }

  companion object {
    @Volatile
    private var remoteTarget: VideoSink? = null

    // The corner of the own video stays for the next calls
    private var isLocalOnLeft = false
    private var isLocalOnTop = false

    val remoteSink = VideoSink { frame ->
      CallVideo.onRemoteFrame(frame.rotatedWidth, frame.rotatedHeight)
      remoteTarget?.onFrame(frame)
    }
  }
}
