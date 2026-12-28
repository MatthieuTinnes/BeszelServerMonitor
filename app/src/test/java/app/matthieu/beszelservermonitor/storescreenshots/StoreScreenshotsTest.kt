package app.matthieu.beszelservermonitor.storescreenshots

import android.graphics.BitmapFactory
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import app.matthieu.beszelservermonitor.BeszelApp
import app.matthieu.beszelservermonitor.R
import app.matthieu.beszelservermonitor.data.local.Accent
import app.matthieu.beszelservermonitor.data.local.Session
import app.matthieu.beszelservermonitor.data.local.ThemeMode
import app.matthieu.beszelservermonitor.data.remote.PocketBaseClient
import app.matthieu.beszelservermonitor.data.remote.RealtimeClient
import app.matthieu.beszelservermonitor.ui.AlertsRoute
import app.matthieu.beszelservermonitor.ui.AppNavigation
import app.matthieu.beszelservermonitor.ui.ContainersRoute
import app.matthieu.beszelservermonitor.ui.DisksRoute
import app.matthieu.beszelservermonitor.ui.FleetRoute
import app.matthieu.beszelservermonitor.ui.SettingsRoute
import app.matthieu.beszelservermonitor.ui.SystemRoute
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.RoborazziTaskType
import com.github.takahirom.roborazzi.captureRoboImage
import okhttp3.HttpUrl.Companion.toHttpUrl
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Writes the Play Store / F-Droid screenshots and feature graphic straight into
 * `fastlane/metadata/android`, rendering the app's real screens, fed by [FakeHub], inside
 * branded frames. Excluded from `test`; run it with
 * `./gradlew :app:testDebugUnitTest -PstoreScreenshots` (see docs/store-screenshots.md).
 *
 * One single test on purpose: the app container and its DataStore are process-wide singletons.
 */
@OptIn(ExperimentalRoborazziApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StoreScreenshotsTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val app: BeszelApp = ApplicationProvider.getApplicationContext()
    private val hub = FakeHub()

    private val record = RoborazziOptions(taskType = RoborazziTaskType.Record)
    private val metadataDir = File("../fastlane/metadata/android").canonicalFile

    /** What the screens show as the hub: a homelab name rather than the fake hub's random port. */
    private val session = Session(HUB_URL, token = "store", email = "admin@homelab.lan", role = "admin")

    @After
    fun tearDown() = hub.close()

    @Test
    fun generate() {
        check(metadataDir.isDirectory) { "fastlane metadata not found at $metadataDir" }
        connectToFakeHub()
        // The settings screen shows the stored theme: make it match the light device it is drawn in.
        runBlocking { app.container.store.setTheme(ThemeMode.LIGHT) }

        val fonts = loadFonts()
        val icon = loadIcon()

        for (locale in StoreLocale.entries) {
            for (target in DeviceTarget.entries) {
                render(locale, target.qualifiers) { set ->
                    storeFrames(locale.copy).forEachIndexed { index, frame ->
                        set { frame(fonts, icon, target.device) }
                        settle(2_500)
                        capture(File(metadataDir, "${locale.folder}/images/${target.folder}/${index + 1}.png"))
                    }
                }
            }
            render(locale, BANNER_QUALIFIERS) { set ->
                set {
                    BannerFrame(
                        copy = locale.copy.banner,
                        appName = app.getString(R.string.app_name),
                        fonts = fonts,
                        icon = icon,
                        screens = listOf({ AppScreen(FleetRoute) }, { AppScreen(SystemRoute(SHOWCASE_SYSTEM)) }),
                        looks = listOf(ScreenLook(dark = false), ScreenLook(dark = true)),
                    )
                }
                settle(2_500)
                capture(File(metadataDir, "${locale.folder}/images/featureGraphic.png"))
            }
        }
    }

    /**
     * Points the app's PocketBase client at [hub] while it believes it talks to [HUB_URL]: the
     * host shown in the screens stays the same from one run to the next.
     */
    private fun connectToFakeHub() {
        val pb = app.container.pb
        val target = hub.url.toHttpUrl()
        val redirected: OkHttpClient = pb.http.newBuilder()
            .addInterceptor { chain ->
                val request = chain.request()
                val url = request.url.newBuilder().scheme(target.scheme).host(target.host).port(target.port).build()
                chain.proceed(request.newBuilder().url(url).build())
            }
            .build()
        PocketBaseClient::class.java.getDeclaredField("http").apply { isAccessible = true }.set(pb, redirected)
        // The realtime client copied pb.http when the container was built: redirect its SSE client too.
        RealtimeClient::class.java.getDeclaredField("sseHttp").apply { isAccessible = true }
            .set(app.container.realtime, redirected.newBuilder().readTimeout(0, TimeUnit.MILLISECONDS).build())
        pb.setBaseUrl(HUB_URL)
        pb.token = session.token
    }

    private fun storeFrames(copy: StoreCopy): List<@Composable (StoreFonts, ImageBitmap, DeviceKind) -> Unit> = listOf(
        feature(copy.fleet, Backdrop.NAVY, Screen(FleetRoute, ScreenLook(dark = false))),
        feature(
            copy.charts, Backdrop.LIGHT,
            Screen(SystemRoute(SHOWCASE_SYSTEM), ScreenLook(dark = true)), Screen(SystemRoute("gpu"), ScreenLook(dark = false)),
        ),
        feature(copy.containers, Backdrop.NAVY, Screen(ContainersRoute(), ScreenLook(dark = true))),
        feature(
            copy.disks, Backdrop.LIGHT,
            Screen(DisksRoute(SHOWCASE_SYSTEM, tab = 0), ScreenLook(dark = false)),
            Screen(DisksRoute(SHOWCASE_SYSTEM, tab = 1), ScreenLook(dark = true)),
        ),
        feature(copy.alerts, Backdrop.NAVY, Screen(AlertsRoute, ScreenLook(dark = false))),
        // Settings in front, light, as the stored theme says; the dark fleet behind shows another accent.
        feature(
            copy.themes, Backdrop.LIGHT,
            Screen(SettingsRoute, ScreenLook(dark = false)), Screen(FleetRoute, ScreenLook(dark = true, accent = Accent.SKY)),
        ),
        { fonts, icon, _ -> ClosingFrame(copy.closing, fonts, icon) },
    )

    private data class Screen(val route: Any, val look: ScreenLook)

    private fun feature(
        copy: FeatureCopy,
        backdrop: Backdrop,
        vararg screens: Screen,
    ): @Composable (StoreFonts, ImageBitmap, DeviceKind) -> Unit = { fonts, _, device ->
        // Tablets get a single device, shown whole: two tablets don't fit the canvas, and a
        // cropped one hides too much of its screen.
        val shown = if (device == DeviceKind.TABLET) screens.take(1) else screens.toList()
        val slots = when {
            device == DeviceKind.TABLET -> listOf(DeviceSlot(x = 60f, top = 184f, width = 240f))
            shown.size == 1 -> listOf(DeviceSlot(x = 46f, top = 262f, width = 268f))
            else -> listOf(DeviceSlot(x = 12f, top = 262f, width = 192f), DeviceSlot(x = 158f, top = 314f, width = 192f))
        }
        FeatureFrame(
            copy = copy,
            backdrop = backdrop,
            fonts = fonts,
            device = device,
            slots = slots,
            screens = shown.map { screen -> @Composable { AppScreen(screen.route) } },
            looks = shown.map { it.look },
        )
    }

    /** The app's real navigation, opened straight at [route]. */
    @Composable
    private fun AppScreen(route: Any) {
        AppNavigation(session, startDestination = route)
    }

    /**
     * Launches a fresh activity under [qualifiers] (locale, size, density) and hands [block] a
     * setter that swaps the whole content, so every frame starts from a new composition: new
     * navigation stacks, new view models.
     */
    private fun render(locale: StoreLocale, qualifiers: String, block: ((@Composable () -> Unit) -> Unit) -> Unit) {
        RuntimeEnvironment.setQualifiers("${locale.qualifier}-$qualifiers")
        Locale.setDefault(locale.locale)
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            var current by mutableStateOf<Pair<Int, @Composable () -> Unit>?>(null)
            scenario.onActivity { activity ->
                activity.setContent { current?.let { (id, content) -> key(id) { content() } } }
            }
            var counter = 0
            block { content ->
                scenario.onActivity { current = ++counter to content }
            }
        }
    }

    private fun capture(file: File) {
        file.parentFile?.mkdirs()
        compose.onRoot().captureRoboImage(file.path, record)
    }

    /**
     * Lets real time pass for the fake hub's answers (OkHttp threads) while advancing the main
     * looper and Compose clock for everything else.
     */
    private fun settle(ms: Long) {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            Thread.sleep(STEP_MS)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS))
            compose.waitForIdle()
        }
    }

    private fun loadFonts(): StoreFonts {
        fun font(name: String, weight: FontWeight): Font {
            val file = File.createTempFile(name, ".ttf").apply { deleteOnExit() }
            checkNotNull(javaClass.getResourceAsStream("/store-fonts/$name.ttf")) { "Missing font $name" }
                .use { input -> file.outputStream().use(input::copyTo) }
            return Font(file, weight)
        }
        return StoreFonts(
            sans = FontFamily(
                font("manrope_regular", FontWeight.Normal),
                font("manrope_semibold", FontWeight.SemiBold),
            ),
            mono = FontFamily.Monospace,
        )
    }

    /** Mipmapped, so the 512 px icon stays smooth when the banner draws it at 60 px. */
    private fun loadIcon(): ImageBitmap =
        BitmapFactory.decodeFile(File(metadataDir, "en-US/images/icon.png").path)
            .apply { setHasMipMap(true) }
            .asImageBitmap()

    private enum class StoreLocale(val qualifier: String, val locale: Locale, val folder: String, val copy: StoreCopy) {
        FRENCH("fr-rFR", Locale.FRANCE, "fr-FR", FrenchCopy),
        ENGLISH("en-rUS", Locale.US, "en-US", EnglishCopy),
    }

    /** Canvas sizes: 1080 x 2160, 1200 x 1920 and 1600 x 2560 — all within Play's 2:1 limit. */
    private enum class DeviceTarget(val folder: String, val qualifiers: String, val device: DeviceKind) {
        PHONE("phoneScreenshots", "w360dp-h720dp-notnight-xxhdpi", DeviceKind.PHONE),
        SEVEN_INCH("sevenInchScreenshots", "w400dp-h640dp-notnight-xxhdpi", DeviceKind.TABLET),
        TEN_INCH("tenInchScreenshots", "w400dp-h640dp-notnight-xxxhdpi", DeviceKind.TABLET),
    }

    private companion object {
        const val HUB_URL = "https://beszel.homelab.lan/"
        /** The system with the richest data: extra disks, containers, services, S.M.A.R.T. */
        const val SHOWCASE_SYSTEM = "nas"
        const val STEP_MS = 50L
        const val BANNER_QUALIFIERS = "w512dp-h250dp-notnight-xhdpi"
    }
}
