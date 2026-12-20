package com.shadowbooks.ui

import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shadowbooks.R

/** The screen a tour step belongs to; the tour walks the student there. */
enum class TourScreen { Library, Store, Study, Device, Timetable, AutomaticQuiz }

/**
 * One step of the «شرح التطبيق» guided tour: a small translucent card that
 * explains one screen or tool in a sentence or two. Tapping it moves to
 * the next step until the whole tour is done.
 *
 * [sinceBuild] is the app build that introduced the feature, so after an
 * update the student only sees the steps for what is actually new — the
 * old steps never repeat.
 */
data class TourStep(
    val id: String,
    val screen: TourScreen,
    val title: String,
    val body: String,
    val sinceBuild: Int,
)

object AppTour {
    /** The newest build published before the tour existed. */
    private const val LAST_BUILD_BEFORE_TOUR = 16

    val steps: List<TourStep> = listOf(
        TourStep(
            "library", TourScreen.Library, "المكتبة",
            "هنا كتبك المدرسية على الرفوف. اضغط أي كتاب لفتحه، والكتاب غير المنزّل بعد ينقلك إلى المتجر لتنزيله أولًا.",
            1,
        ),
        TourStep(
            "search", TourScreen.Library, "البحث",
            "من عدسة البحث في المكتبة ابحث في كل الكتب والملفات دفعة واحدة، وكل نتيجة تظهر بغلافها الأصلي كما تعرفها.",
            1,
        ),
        TourStep(
            "book-details", TourScreen.Library, "صفحة الكتاب",
            "اضغط أي كتاب في المكتبة لتفتح صفحته، ومنها تصل إلى قراءته واختباراته ونماذجه المعتمدة في مكان واحد.",
            29,
        ),
        TourStep(
            "volume-chooser", TourScreen.Library, "أجزاء الكتاب",
            "إذا كان الكتاب مقسمًا إلى أجزاء تظهر لك قائمة الأجزاء أولًا؛ اختر الجزء الذي تريده ليُفتح مباشرة في القارئ.",
            29,
        ),
        TourStep(
            "store", TourScreen.Store, "المتجر",
            "من هنا تنزّل الكتب والملخصات والاختبارات ملفًا ملفًا، وكل ملف يصل إلى مكانه الصحيح جاهزًا للقراءة دون إنترنت.",
            1,
        ),
        TourStep(
            "preview", TourScreen.Store, "قراءة الملف",
            "اضغط أي ملف في المتجر لتفتح واجهة «قراءة الملف» الصغيرة وتقرأ أول ٦ صفحات منه، ثم أكمل في القارئ الكامل متى شئت.",
            17,
        ),
        TourStep(
            "study", TourScreen.Study, "الملخصات والاختبارات",
            "ملخصات ونماذج مرتبة حسب المادة، وبينها «المميز الذهبي في اللغة الإنجليزية» بوحداته. اضغط المادة لعرض ملفاتها وفتح ما تريد.",
            1,
        ),
        TourStep(
            "device", TourScreen.Device, "ملفات الهاتف",
            "بعد إذن الوصول تظهر هنا ملفات PDF الموجودة في هاتفك تلقائيًا، وتفتحها وتقرأها من داخل التطبيق نفسه.",
            1,
        ),
        TourStep(
            "two-finger-resume", TourScreen.Library, "متابعة القراءة بإصبعين",
            "بعد أن تقرأ كتابًا، انقر بإصبعين معًا نقرة سريعة وثابتة في أي موضع لفتح آخر كتاب عند آخر صفحة قرأتها. تعمل في صفحات الشريط والملخصات والاختبارات والاختبار الآلي؛ أمّا داخل قارئ PDF فإيماءة الإصبعين تبقى للتكبير.",
            21,
        ),
        TourStep(
            "automatic-quiz-packs", TourScreen.AutomaticQuiz, "الاختبار الآلي والنماذج المعتمدة",
            "بعد اختيار المادة، اختر سنة الاختبار والنموذج من هذه الصفحة. تظهر هنا النماذج المعتمدة القابلة للتنزيل وحزم JSON، من دون إدراج حزم الاختبار الآلي في قوائم المتجر. النموذج القرآني المضمّن يعمل دون إنترنت؛ يصحح التطبيق الأسئلة ذات مفتاح الإجابة، أما السؤال الكتابي فتراجع إجابته بنفسك.",
            21,
        ),
        TourStep(
            "quiz-timer", TourScreen.AutomaticQuiz, "مؤقت النموذج",
            "كل نموذج اختبار آلي مدته ٣ ساعات، ويظهر المؤقت أعلى الصفحة. إذا خرجت قبل إنهائه يُحفظ النموذج بوقته المتبقي، ولا يُستأنف إلا عند اختياره صراحةً.",
            29,
        ),
        TourStep(
            "physics-data", TourScreen.AutomaticQuiz, "جدول ثوابت الفيزياء",
            "في نماذج الفيزياء يظهر جدول الثوابت الفيزيائية أعلى كل سؤال، ويسمح باستخدام الآلة الحاسبة أثناء الاختبار.",
            29,
        ),
        TourStep(
            "written-check", TourScreen.AutomaticQuiz, "تصحيح السؤال الكتابي",
            "في أسئلة الحفظ اكتب إجابتك ثم اضغط «قم بتصحيحه» لمقارنتها بالنص. وفي التعبير الحر اختر الموضوع واكتب الأسطر المطلوبة ثم اضغط «تصحيح» لفحص الشروط الشكلية فقط، لا لتقييم اللغة والأفكار. تُحفظ مسودتك عند الخروج.",
            29,
        ),
        TourStep(
            "quiz-results", TourScreen.AutomaticQuiz, "النتيجة وسجل المحاولات",
            "بعد إنهاء النموذج تظهر النتيجة مع مراجعة كل سؤال، ويحفظ سجل المحاولات نتائجك السابقة لكل نموذج.",
            29,
        ),
        TourStep(
            "new-store-badge", TourScreen.Store, "الملفات الجديدة في المتجر",
            "عند إضافة ملف جديد لأول مرة، تظهر شارة New الحمراء على غلافه ثم تختفي تلقائيًا بعد 14 يومًا. لا يظهر تاريخ الإضافة أو عدّاد المدة على شاشة المتجر.",
            22,
        ),
        TourStep(
            "timetable", TourScreen.Timetable, "الجدول",
            "رتّب جدولك الدراسي هنا، وارجع إليه في أي وقت من الشريط السفلي.",
            1,
        ),
        TourStep(
            "settings", TourScreen.Library, "الإعدادات",
            "من الترس في الأعلى تفتح الإعدادات: سلة المحذوفات، ملفاتك المحمّلة، إرسال الملفات واستيرادها، وتذكير المذاكرة اليومي.",
            1,
        ),
        TourStep(
            "trash", TourScreen.Library, "سلة المحذوفات",
            "الملفات التي تحذفها من هاتفك تذهب إلى سلة المحذوفات لمدة ٣٠ يومًا، ويمكنك استرجاعها قبل أن تُمسح نهائيًا.",
            29,
        ),
        TourStep(
            "support", TourScreen.Library, "فريق الدعم",
            "في الإعدادات تجد «فريق الدعم»: إذا واجهتك أي مشكلة اضغط أيقونة واتساب هناك وبلّغنا، وسنصلحها في أقرب تحديث.",
            17,
        ),
        TourStep(
            "bell-schedule", TourScreen.Timetable, "مواعيد الحصص",
            "في الجدول يمكنك عرض مواعيد الحصص (الجرس) وربط ملف بكل حصة لتجده جاهزًا عند المذاكرة.",
            29,
        ),
        TourStep(
            "reader", TourScreen.Library, "القارئ",
            "داخل أي كتاب: مرّر بين الصفحات، ومن القائمة فعّل الوضع الليلي والعلامات والحاسبة العلمية وترجمة الصفحات الأجنبية. بالتوفيق في مذاكرتك!",
            1,
        ),
    )

    private const val PREFS = "app_tour"
    private const val KEY_SEEN_BUILD = "seen_build"

    /**
     * The steps this student still has to see at [currentBuild]: a fresh
     * install gets the whole tour; an update gets only the steps whose
     * features arrived after the build they last completed the tour at.
     */
    fun pendingSteps(context: Context, currentBuild: Int): List<TourStep> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.contains(KEY_SEEN_BUILD)) {
            val seen = prefs.getInt(KEY_SEEN_BUILD, currentBuild)
            return steps.filter { it.sinceBuild > seen && it.sinceBuild <= currentBuild }
        }
        // No tour record yet: a phone that UPDATED to this build must not
        // be lectured about old features — only what is new since the last
        // published build. A truly fresh install gets the full tour.
        return if (isFreshInstall(context)) {
            steps.filter { it.sinceBuild <= currentBuild }
        } else {
            steps.filter { it.sinceBuild > LAST_BUILD_BEFORE_TOUR && it.sinceBuild <= currentBuild }
        }
    }

    fun markSeen(context: Context, build: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_SEEN_BUILD, build)
            .apply()
    }

    private fun isFreshInstall(context: Context): Boolean = try {
        val info = if (android.os.Build.VERSION.SDK_INT >= 33) {
            context.packageManager.getPackageInfo(
                context.packageName,
                PackageManager.PackageInfoFlags.of(0),
            )
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0)
        }
        info.firstInstallTime == info.lastUpdateTime
    } catch (e: Exception) {
        true
    }
}

private val TourFont = FontFamily(
    Font(R.font.tajawal_regular),
    Font(R.font.tajawal_extrabold, FontWeight.ExtraBold),
)
private val TourCyan = Color(0xFF65D4FA)

/**
 * The tour card itself: small, translucent, floating above the bottom bar.
 * Tapping anywhere on it (or «التالي») dismisses this step and brings the
 * next one, until the exploration is complete.
 */
@Composable
fun TourStepCard(
    step: TourStep,
    index: Int,
    total: Int,
    onNext: () -> Unit,
    onSkip: () -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier.align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 14.dp)
                .padding(bottom = 86.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xE6122338))
                .border(1.dp, TourCyan.copy(alpha = 0.55f), RoundedCornerShape(16.dp))
                .clickable(role = Role.Button, onClick = onNext)
                .padding(horizontal = 14.dp, vertical = 11.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    step.title,
                    color = Color.White,
                    fontFamily = TourFont,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 15.sp,
                )
                Text(
                    "خطوة ${index + 1} من $total",
                    color = TourCyan,
                    fontFamily = TourFont,
                    fontSize = 11.sp,
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                step.body,
                color = Color(0xFFE0E9F4),
                fontFamily = TourFont,
                fontSize = 12.5.sp,
                lineHeight = 18.sp,
            )
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onSkip) {
                    Text("تخطي", color = Color(0xFF9DADC0), fontFamily = TourFont, fontSize = 12.sp)
                }
                TextButton(onClick = onNext) {
                    Text(
                        if (index + 1 >= total) "إنهاء" else "التالي",
                        color = TourCyan,
                        fontFamily = TourFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                    )
                }
            }
        }
    }
}
