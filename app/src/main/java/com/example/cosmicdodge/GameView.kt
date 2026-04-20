package com.example.cosmicdodge

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.random.Random

@SuppressLint("ViewConstructor")
class GameView(context: Context) : SurfaceView(context), SurfaceHolder.Callback, Runnable {

    private var gameThread: Thread? = null
    @Volatile
    private var running = false

    private val holderLock = Any()

    private val paintBg = Paint().apply { color = Color.parseColor("#0D1117") }
    private val paintPlayer = Paint().apply {
        isAntiAlias = true
        color = Color.parseColor("#7C4DFF")
    }
    private val paintHazard = Paint().apply {
        isAntiAlias = true
        color = Color.parseColor("#FF5252")
    }
    private val paintHud = Paint().apply {
        isAntiAlias = true
        color = Color.WHITE
        textSize = 48f
        textAlign = Paint.Align.LEFT
    }
    private val paintHint = Paint().apply {
        isAntiAlias = true
        color = Color.parseColor("#B0BEC5")
        textSize = 40f
        textAlign = Paint.Align.CENTER
    }
    private val paintTitle = Paint().apply {
        isAntiAlias = true
        color = Color.WHITE
        textSize = 64f
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }

    private var widthPx = 0f
    private var heightPx = 0f

    private var targetPlayerX = 0f
    private var playerX = 0f
    private val playerHalf = 56f
    private val playerBottomMargin = 120f
    private val playerRect = RectF()

    private data class Hazard(
        var y: Float,
        val centerX: Float,
        val halfW: Float,
        val halfH: Float,
        var speed: Float
    )

    private val hazards = ArrayList<Hazard>()
    private var spawnAccumulator = 0f
    private var baseSpeed = 380f

    private var score = 0
    private var highScore = 0
    private var state = State.Menu

    private enum class State { Menu, Playing, GameOver }

    init {
        holder.addCallback(this)
        isFocusable = true
    }

    override fun surfaceCreated(holder: SurfaceHolder) {}

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        widthPx = width.toFloat()
        heightPx = height.toFloat()
        if (state == State.Menu) {
            playerX = widthPx / 2f
            targetPlayerX = playerX
        }
        synchronized(this) {
            if (gameThread == null) {
                running = true
                gameThread = Thread(this).also { it.start() }
            }
        }
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        running = false
        try {
            gameThread?.join()
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        synchronized(this) {
            gameThread = null
        }
    }

    override fun run() {
        var last = System.nanoTime()
        while (running) {
            val now = System.nanoTime()
            val dt = ((now - last) / 1_000_000_000f).coerceIn(0f, 0.05f)
            last = now

            update(dt)
            drawFrame()

            val frameNs = 16_666_667L
            val elapsed = System.nanoTime() - now
            val sleepNs = frameNs - elapsed
            if (sleepNs > 0) {
                try {
                    val ms = sleepNs / 1_000_000
                    val ns = (sleepNs % 1_000_000).toInt()
                    Thread.sleep(ms, ns)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                }
            }
        }
    }

    private fun difficulty(): Float = 1f + score / 5000f

    private fun update(dt: Float) {
        if (widthPx <= 0f || state != State.Playing) return

        score += (dt * 120).toInt()
        val diff = difficulty()
        baseSpeed = min(720f, 380f + score / 40f)

        val lerp = min(1f, dt * 14f)
        playerX += (targetPlayerX - playerX) * lerp
        playerX = playerX.coerceIn(playerHalf, widthPx - playerHalf)

        val playerTop = heightPx - playerBottomMargin - playerHalf * 2f
        playerRect.set(
            playerX - playerHalf,
            playerTop,
            playerX + playerHalf,
            playerTop + playerHalf * 2f
        )

        spawnAccumulator += dt
        val spawnEvery = max(0.35f, 1.1f - diff * 0.08f)
        if (spawnAccumulator >= spawnEvery) {
            spawnAccumulator = 0f
            val hw = Random.nextFloat() * 40f + 36f
            val hh = Random.nextFloat() * 28f + 22f
            val margin = hw + 8f
            val cx = Random.nextFloat() * (widthPx - 2f * margin) + margin
            hazards.add(
                Hazard(
                    y = -hh - 10f,
                    centerX = cx,
                    halfW = hw,
                    halfH = hh,
                    speed = baseSpeed * (0.85f + Random.nextFloat() * 0.35f)
                )
            )
        }

        val iterator = hazards.iterator()
        while (iterator.hasNext()) {
            val h = iterator.next()
            h.y += h.speed * dt * diff.toDouble().pow(0.25).toFloat()

            val hazardRect = RectF(
                h.centerX - h.halfW,
                h.y - h.halfH,
                h.centerX + h.halfW,
                h.y + h.halfH
            )
            if (RectF.intersects(playerRect, hazardRect)) {
                highScore = max(highScore, score)
                state = State.GameOver
                break
            }
            if (h.y - h.halfH > heightPx + 40f) {
                iterator.remove()
            }
        }
    }

    private fun drawFrame() {
        if (!holder.surface.isValid) return
        val c = holder.lockCanvas() ?: return
        synchronized(holderLock) {
            try {
                c.drawRect(0f, 0f, widthPx, heightPx, paintBg)

                when (state) {
                    State.Menu -> {
                        val cx = widthPx / 2f
                        val cy = heightPx / 2f - 40f
                        c.drawText("COSMIC DODGE", cx, cy, paintTitle)
                        c.drawText("Tap to start", cx, cy + 90f, paintHint)
                        c.drawText("Drag to move your ship", cx, cy + 150f, paintHint)
                    }

                    State.Playing, State.GameOver -> {
                        for (h in hazards) {
                            val r = RectF(
                                h.centerX - h.halfW,
                                h.y - h.halfH,
                                h.centerX + h.halfW,
                                h.y + h.halfH
                            )
                            c.drawRoundRect(r, 16f, 16f, paintHazard)
                        }

                        val path = android.graphics.Path().apply {
                            val px = playerX
                            val pt = playerRect.top
                            val pb = playerRect.bottom
                            moveTo(px, pt)
                            lineTo(px - playerHalf, pb)
                            lineTo(px + playerHalf, pb)
                            close()
                        }
                        c.drawPath(path, paintPlayer)

                        c.drawText("Score $score", 32f, 72f, paintHud)
                        c.drawText("Best $highScore", 32f, 128f, paintHud)

                        if (state == State.GameOver) {
                            val cx = widthPx / 2f
                            val cy = heightPx / 2f
                            c.drawText("Game over", cx, cy - 30f, paintTitle)
                            c.drawText("Score $score", cx, cy + 40f, paintHint)
                            c.drawText("Tap to play again", cx, cy + 100f, paintHint)
                        }
                    }
                }
            } finally {
                holder.unlockCanvasAndPost(c)
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (widthPx > 0f) {
            targetPlayerX = event.x.coerceIn(playerHalf, widthPx - playerHalf)
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                when (state) {
                    State.Menu -> {
                        resetGame()
                        state = State.Playing
                    }

                    State.GameOver -> {
                        resetGame()
                        state = State.Playing
                    }

                    State.Playing -> {}
                }
            }
        }
        return true
    }

    private fun resetGame() {
        hazards.clear()
        spawnAccumulator = 0f
        score = 0
        baseSpeed = 380f
        if (widthPx > 0f) {
            playerX = widthPx / 2f
            targetPlayerX = playerX
        }
        val playerTop = heightPx - playerBottomMargin - playerHalf * 2f
        playerRect.set(
            playerX - playerHalf,
            playerTop,
            playerX + playerHalf,
            playerTop + playerHalf * 2f
        )
    }
}
