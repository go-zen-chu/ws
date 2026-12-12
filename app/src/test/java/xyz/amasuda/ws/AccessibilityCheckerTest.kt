package xyz.amasuda.ws

import android.app.Activity
import android.graphics.Color
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

/** Makes sure the checks in [AccessibilityTest] really catch problems under Robolectric, so their passing means something. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = AccessibilityTest.WIDE)
class AccessibilityCheckerTest {
    @Test
    fun ifAScreenBreaksTheGuidelines_itShouldReportEachProblem() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        activity.setContentView(LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
            addView(TextView(activity).apply {
                text = "Faint text"
                textSize = 14f
                setTextColor(0xFFDDDDDD.toInt())
            })
            addView(TextView(activity).apply {
                text = "Tiny"
                setTextColor(Color.BLACK)
                setOnClickListener {}
            }, WRAP_CONTENT, WRAP_CONTENT)
            addView(ImageView(activity).apply {
                setImageResource(R.drawable.ic_search)
                minimumWidth = 200
                minimumHeight = 200
                setOnClickListener {}
            })
            repeat(2) {
                addView(TextView(activity).apply {
                    text = "Same"
                    setTextColor(Color.BLACK)
                    minWidth = 200
                    minHeight = 200
                    setOnClickListener {}
                })
            }
        })
        ShadowLooper.idleMainLooper()

        val found = AccessibilityTest.accessibilityErrors(activity.window.decorView).map { it.sourceCheckClass.simpleName }.toSet()

        listOf("TextContrastCheck", "TouchTargetSizeCheck", "SpeakableTextPresentCheck", "DuplicateSpeakableTextCheck").forEach {
            assertTrue("$it was not reported; found $found", it in found)
        }
    }
}
