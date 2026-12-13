package org.gzook.ohanyan.ui

import org.gzook.ohanyan.BuildConfig
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** All UI copy, in Armenian. */
object Str {
    const val school = "Օհանյան կրթահամալիր"
    const val addChild = "Ավելացնել աշակերտ"
    const val noChildrenTitle = "Դեռ աշակերտ չկա"
    const val noChildrenBody = "Ավելացրեք աշակերտին՝ դպրոցի կայքի նրա օգտանունով և գաղտնաբառով։"

    const val newChild = "Նոր աշակերտ"
    const val newChildHint =
        "Մուտքագրեք այն տվյալները, որոնցով աշակերտը մտնում է դպրոցի կայք։ Նրա անունը կվերցվի կայքից։ Տվյալները պահվում են միայն այս սարքում՝ գաղտնագրված։"
    const val add = "Ավելացնել"
    const val editChild = "Խմբագրել աշակերտին"
    const val save = "Պահպանել"
    const val userName = "Օգտանուն"
    const val password = "Գաղտնաբառ"
    const val showPassword = "Ցույց տալ գաղտնաբառը"
    const val hidePassword = "Թաքցնել գաղտնաբառը"

    const val back = "Հետ"
    const val more = "Այլ գործողություններ"
    const val schedule = "Դասացուցակ"
    const val homework = "Տնային"
    const val absences = "Բացականեր"
    const val journal = "Մատյան"
    const val edit = "Խմբագրել"
    const val remove = "Հեռացնել"
    const val removeTitle = "Հեռացնե՞լ աշակերտին"
    fun removeBody(name: String) = "«$name» — մուտքի տվյալները կջնջվեն այս սարքից։"
    const val cancel = "Չեղարկել"
    const val choose = "Ընտրել"

    const val today = "Այսօր"
    const val pickDate = "Ընտրել ամսաթիվ"
    const val prevWeek = "Նախորդ շաբաթ"
    const val nextWeek = "Հաջորդ շաբաթ"
    const val freePeriod = "Ազատ ժամ"
    const val noLessons = "Այս օրը դասեր չկան"
    const val emptySchedule = "Դասացուցակը դատարկ է"
    const val noHomework = "Այս օրվա համար տնային աշխատանք չկա"
    const val share = "Կիսվել"
    const val shareTitle = "Կիսվել տնային աշխատանքով"
    const val shareSchedule = "Կիսվել դասացուցակով"

    const val noAbsences = "Բացականեր չկան"
    const val absencesTotal = "Բաց թողնված դասեր"

    /** A short semester filter title; the portal sends long ones. */
    fun semester(title: String) = when (title.trim()) {
        "Առաջին կիսամյակ" -> "Ա կիսամյակ"
        "Երկրորդ կիսամյակ" -> "Բ կիսամյակ"
        else -> title
    }

    const val noJournal = "Այս ամսում գրառումներ չկան"
    /** The legend under the journal: what the absence mark means. */
    const val absentMark = "Բ — բացակա"

    /** A three-letter month filter title; [id] is the calendar month number, [title] the portal's name for it. */
    fun month(id: String, title: String) =
        id.toIntOrNull()?.takeIf { it in 1..12 }?.let { monthShort[it - 1].replaceFirstChar(Char::uppercaseChar) } ?: title

    const val notifications = "Ծանուցումներ"
    const val noNotifications = "Դեռ ծանուցումներ չկան"
    fun showAll(count: Int) = "Ցույց տալ բոլորը ($count)"
    const val shareNotification = "Կիսվել ծանուցումով"

    /** Banner over data shown from the device cache because the refresh failed. */
    fun offlineSince(at: LocalDateTime, today: LocalDate): String {
        val day = if (at.toLocalDate() == today) "այսօր" else dayMonth(at.toLocalDate(), today)
        return "Անցանց · թարմացվել է $day, ${at.format(Clock)}"
    }

    const val settings = "Կարգավորումներ"
    const val theme = "Թեմա"
    const val mainScreen = "Գլխավոր էկրան"
    const val childrenList = "Աշակերտների ցուցակ"
    const val themeSystem = "Համակարգային"
    const val themeLight = "Լուսավոր"
    const val themeDark = "Մութ"
    const val themeSolarized = "Solarized"

    const val about = "Հավելվածի մասին"
    const val version = "Տարբերակ"
    const val packageId = "Փաթեթ"
    const val server = "Սերվեր"
    const val installed = "Տեղադրվել է"
    const val updated = "Թարմացվել է"
    const val sourceCode = "Ելակետային կոդը GitHub-ում"
    val aboutNote =
        if (BuildConfig.STUDENT) "Այս հավելվածը բաց կոդով է՝ ստեղծված ծնողի կողմից աշակերտների համար։ Հաջողություն ուսման մեջ։"
        else "Այս հավելվածը բաց կոդով է՝ ստեղծված ծնողի կողմից ծնողների համար։ Հաջողություն ձեզ և ձեր երեխաներին։"

    const val signIn = "Մուտք"
    const val signInHint =
        "Մուտքագրեք այն օգտանունը և գաղտնաբառը, որոնցով մտնում եք դպրոցի կայք։ Դրանք պահվում են միայն այս սարքում՝ գաղտնագրված։"
    const val signOut = "Դուրս գալ"
    const val signOutTitle = "Դուրս գա՞լ"
    const val signOutBody = "Մուտքի տվյալները և պահված տվյալները կջնջվեն այս սարքից։"
    fun unreadNotifications(count: Int) = "Ծանուցումներ, $count չկարդացված"

    const val retry = "Կրկնել"
    const val fillAll = "Լրացրեք բոլոր դաշտերը"
    const val wrongCredentials = "Սխալ օգտանուն կամ գաղտնաբառ"
    const val duplicate = "Այս աշակերտն արդեն ավելացված է"
    const val noNetwork = "Կապ չկա։ Ստուգեք ինտերնետը և փորձեք կրկին։"
    const val noToken = "Սերվերը մուտքի բանալի չվերադարձրեց"
    const val unknownError = "Ինչ-որ բան սխալ ստացվեց"
    fun serverError(code: Int) = "Սերվերի սխալ ($code)"
    fun httpError(code: Int) = "Սխալ ($code)"

    /** Monday first, indexed by java.time DayOfWeek.value - 1. */
    val weekdayFull = listOf("Երկուշաբթի", "Երեքշաբթի", "Չորեքշաբթի", "Հինգշաբթի", "Ուրբաթ", "Շաբաթ", "Կիրակի")
    val weekdayShort = listOf("Երկ", "Երք", "Չրք", "Հնգ", "Ուրբ", "Շբթ", "Կիր")

    private val monthGenitive = listOf(
        "հունվարի", "փետրվարի", "մարտի", "ապրիլի", "մայիսի", "հունիսի",
        "հուլիսի", "օգոստոսի", "սեպտեմբերի", "հոկտեմբերի", "նոյեմբերի", "դեկտեմբերի",
    )

    /** The standard Armenian three-letter month abbreviations. */
    private val monthShort = listOf("հնվ", "փտվ", "մրտ", "ապր", "մյս", "հնս", "հլս", "օգս", "սեպ", "հոկ", "նոյ", "դեկ")

    fun dayMonth(date: LocalDate, today: LocalDate): String {
        val base = "${date.dayOfMonth} ${monthGenitive[date.monthValue - 1]}"
        return if (date.year == today.year) base else "$base ${date.year}"
    }

    /** As [dayMonth], with the month cut to three letters. */
    fun dayMonthShort(date: LocalDate, today: LocalDate): String {
        val base = "${date.dayOfMonth} ${monthShort[date.monthValue - 1]}"
        return if (date.year == today.year) base else "$base ${date.year}"
    }

    fun weekday(date: LocalDate): String = weekdayFull[date.dayOfWeek.value - 1]

    fun message(error: AppError): String = when (error) {
        AppError.WrongCredentials -> wrongCredentials
        AppError.FillAll -> fillAll
        AppError.Duplicate -> duplicate
        AppError.NoNetwork -> noNetwork
        AppError.NoToken -> noToken
        AppError.Unknown -> unknownError
        is AppError.Server -> serverError(error.code)
        is AppError.Http -> httpError(error.code)
    }

    private val Clock = DateTimeFormatter.ofPattern("HH:mm")
}
