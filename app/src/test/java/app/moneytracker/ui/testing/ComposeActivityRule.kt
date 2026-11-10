package app.moneytracker.ui.testing

import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.test.core.app.ApplicationProvider
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import org.robolectric.Shadows.shadowOf

/**
 * Compose-правилу нужна пустая Activity-хозяин. Обычно её добавляет в манифест артефакт ui-test-manifest,
 * но debug-сборка здесь ставится и как основное приложение (-PmainApp) — лишняя экспортированная Activity
 * в нём не нужна. Поэтому регистрируем её только в Robolectric. Правило должно идти раньше Compose-правила.
 */
class ComposeActivityRule : TestWatcher() {
    override fun starting(description: Description?) {
        val app = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app.packageName, ComponentActivity::class.java.name))
    }
}
