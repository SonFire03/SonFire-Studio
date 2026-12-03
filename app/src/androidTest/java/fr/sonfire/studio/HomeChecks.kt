package fr.sonfire.studio

import android.app.Instrumentation
import android.app.UiAutomation
import android.content.Intent
import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/** Visual/navigation fixtures only: no project creation, import or deletion. */
internal object HomeChecks {
    fun run(runner: Instrumentation) {
        var activity: MainActivity?=null
        val checks=mutableListOf<String>()
        var result=Bundle();var code=0
        val calls=List(4) {AtomicInteger()}
        fun content(busy: Boolean=false) {runner.runOnMainSync {requireNotNull(activity).setContent {StudioTheme {
            androidx.compose.material3.Surface(color=androidx.compose.material3.MaterialTheme.colorScheme.background,contentColor=androidx.compose.material3.MaterialTheme.colorScheme.onSurface) {
                Welcome(busy,{calls[0].incrementAndGet()},{calls[1].incrementAndGet()},{calls[2].incrementAndGet()},{calls[3].incrementAndGet()})
            }
        }}};runner.waitForIdleSync();Thread.sleep(500)}
        fun find(value: String): AccessibilityNodeInfo? {
            fun visit(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
                if(node.packageName?.toString()==runner.targetContext.packageName && (node.text?.toString()==value || node.contentDescription?.toString()==value))return node
                for(i in 0 until node.childCount) {val child=node.getChild(i) ?: continue;visit(child)?.let {return it}}
                return null
            }
            return runner.uiAutomation.rootInActiveWindow?.let {visit(it)}
        }
        fun click(resource: Int) {
            val label=runner.targetContext.getString(resource)
            var node=requireNotNull(find(label))
            node.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.id)
            runner.waitForIdleSync();Thread.sleep(150)
            node=requireNotNull(find(label))
            while(!node.isClickable)node=requireNotNull(node.parent)
            check(node.isEnabled && node.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            runner.waitForIdleSync()
        }
        fun capture(name: String) {
            runner.uiAutomation.takeScreenshot()?.let {bitmap ->
                File(runner.targetContext.cacheDir,name).outputStream().use {bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)}
                bitmap.recycle()
            } ?: error("Screenshot unavailable")
        }
        fun rotate(rotation: Int) {
            val monitor=runner.addMonitor(MainActivity::class.java.name,null,false)
            try {
                check(runner.uiAutomation.setRotation(rotation))
                val resumed=runner.waitForMonitorWithTimeout(monitor,5000)
                if(resumed is MainActivity)activity=resumed
                content()
            } finally {runner.removeMonitor(monitor)}
        }
        try {
            check(runner.uiAutomation.setRotation(UiAutomation.ROTATION_FREEZE_0))
            activity=runner.startActivitySync(Intent(runner.targetContext,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
            content()
            check(find(runner.targetContext.getString(R.string.home_headline))!=null)
            capture("studio-welcome-ui-preview.png");checks+="portrait_home_rendered"
            listOf(R.string.new_photo,R.string.video_open,R.string.projects,R.string.import_project).forEach {click(it)}
            check(calls.all {it.get()==1});checks+="four_home_routes_called_once"
            rotate(UiAutomation.ROTATION_FREEZE_90)
            check(find(runner.targetContext.getString(R.string.new_photo))!=null && find(runner.targetContext.getString(R.string.video_open))!=null)
            capture("studio-welcome-landscape-preview.png");checks+="landscape_home_rendered"
            rotate(UiAutomation.ROTATION_FREEZE_0)
            check(find(runner.targetContext.getString(R.string.home_headline))!=null);checks+="portrait_after_rotation_rendered"
            result=Bundle().apply {putString("stream","PASS ${checks.size} home UI checks\n"+checks.joinToString("\n")+"\n")}
        } catch(t: Throwable) {
            code=1
            runCatching {capture("studio-home-failure.png")}
            result=Bundle().apply {putString("stream","FAIL ${t.javaClass.simpleName} after ${checks.size} home UI checks\n"+checks.joinToString("\n")+"\n"+t.stackTrace.firstOrNull {it.className.contains("HomeChecks")}+"\n")}
        } finally {runner.runOnMainSync {activity?.finish()};runCatching {runner.uiAutomation.setRotation(UiAutomation.ROTATION_UNFREEZE)}}
        runner.finish(code,result)
    }
}
