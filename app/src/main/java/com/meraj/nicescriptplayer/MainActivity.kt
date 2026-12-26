package com.meraj.nicescriptplayer

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.ClipData
import android.content.ClipboardManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import androidx.documentfile.provider.DocumentFile
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.ReturnCode
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("nice_script_player", MODE_PRIVATE) }
    private lateinit var folderStatus: TextView
    private lateinit var ttsStatus: TextView
    private val folderPicker = 7101
    private val txtFilePicker = 7102
    private val bgmFilePicker = 7103
    @Volatile private var selectedBgmUri: Uri? = null
    @Volatile private var bgmPickerLatch: CountDownLatch? = null
    private var activeInputBridge: AndroidInputBridge? = null
    private var player: MediaPlayer? = null
    private var terminalDialog: AlertDialog? = null
    private var terminalText: TextView? = null
    private var terminalStatus: TextView? = null
    private var terminalScroll: ScrollView? = null
    private var dashboardPage: LinearLayout? = null
    private var themeButton: TextView? = null
    private var isLightTheme: Boolean = false
    private val sections = listOf(
        "Book Reader" to "book_read1.py",
        "Cartoon Talking" to "cartoon_talking.py",
        "Auto Detect Script MP3" to "auto_detect_script_mp3.py",
        "Hindi Script MP3" to "hindi_script_mp3.py",
        "Pro Urdu MP3" to "pro_urdu_script_mp3.py",
        "Male Female MP3" to "male_female_mp3.py"
    )


    // Hinglish help text is kept beside the workflow list to match the Python scripts.
    private val scriptGuides = listOf(
        """KYA BANATA HAI
Book Reader aapki TXT story ko selected narrator ki awaaz mein line-by-line read karke animated talking-character video (MP4) banata hai.

TXT FILE KAISE LIKHEIN
• Har non-empty line ko ek sentence ya paragraph rakhein.
• Puri file ek hi narrator (Male ya Female) padhega; yahan line-by-line speaker change nahi hota.
• Urdu/Hindi text normal likhein. Arabic sentence ko { } ke andar likhein.
• Example:
Assalamualaikum dosto, aaj hum ek nayi kahani sunenge.
{بِسْمِ اللَّهِ الرَّحْمَٰنِ الرَّحِيمِ}
Aaj hum apni kahani shuru karte hain.

SUBTITLE TXT KAISE BANAYEIN
• Subtitle ke liye alag plain TXT file banayein; speech/dialogue TXT ke andar subtitle mix na karein.
• Subtitle file ki pehli non-empty line, speech file ki pehli non-empty line ke saath; doosri line doosri speech line ke saath match hoti hai.
• Har speech line ke liye subtitle ki ek line likhein. Subtitle ko chhota, readable aur usi dialogue ka translation/caption rakhein.
• Kisi particular line par subtitle nahi chahiye to us position par "-" ya "blank" likhein. Ye placeholder line count mein rahega aur screen par text box nahi dikhayega.
• IMPORTANT: Subtitle file mein sirf khaali/empty line mat chhodein; Python reader empty lines hata deta hai, isse agle subtitles galat dialogue se match ho sakte hain. "-" use karein.
• Subtitle file chhoti ho to baaki unmatched speech lines par subtitle nahi aayega. Extra subtitle lines ka use nahi hoga.
Example (Speech TXT: 3 lines)
Assalamualaikum dosto.
Aaj hum ek kahani sunenge.
Shukriya.

Matching Subtitle TXT:
नमस्कार दोस्तों।
-
Thank you.

Subtitle optional hai; file path blank/skip karne par koi subtitle nahi dikhega. Text video ke neeche caption box mein render hota hai.

SCENE IMAGE FILE NAME KAISE RAKHEIN
• Optional scene pictures ko connected Assets/scenes/ folder ke andar rakhein.
• Image ka naam us speech line ke number par rakhein: pehli line = 1, doosri = 2, teesri = 3.
• Supported examples: 1.png, 2.jpg, 03.webp, scene_4.png, img05.jpeg.
• Supported extensions: .png, .jpg, .jpeg, .webp.
• Code pehle number format (1, 01, 001), phir scene_number aur img_number format check karta hai. Har format mein PNG, JPG, JPEG, WEBP isi order mein check hote hain.
• Example: line 1 ke liye 1.png; line 2 ke liye 2.png; line 3 ke liye 3.jpg.
• Ek line ke liye multiple image formats mat rakhein; pehli matching file hi use hogi.

DEFAULT IMAGE KYA HOGA?
• Agar Assets/scenes mein us line number ki matching image nahi mile, to app default background.png aur selected Male/Female character images se scene banata hai.
• Scene image optional hai; har line ke liye image dena zaroori nahi. Matching image milne par woh scene mein use hoti hai.
DEFAULT CHARACTER/BACKGROUND FILES (Assets root):
male_1.png, male_2.png, female_1.png, female_2.png, background.png.

SETTINGS
Language Hindi/Urdu aur Narrator Male/Female select karein. Output MP4 milega.

YAAD RAHE
Arabic ke liye {Arabic text} likhein. Braces ke bahar ka text Urdu voice mein padha jayega.""",
        """KYA BANATA HAI
Cartoon Talking aapki dialogue TXT ko animated Male/Female cartoon scenes ke saath MP4 video banata hai.

DIALOGUE TXT KA RULE
Har non-empty line ek dialogue turn hai. Har line par speaker automatically alternate hota hai:
• Start Male: Line 1 Male, Line 2 Female, Line 3 Male, Line 4 Female…
• Start Female: Line 1 Female, Line 2 Male, Line 3 Female, Line 4 Male…
Blank lines ignore hoti hain. Male/Female naam ya labels likhne ki zaroorat nahi.

EXAMPLE (Start Male)
Assalamualaikum, aap kaise hain?
Main bilkul theek hoon, aap sunaiye.
Aaj hum ek naya topic shuru karenge.
Ji, main sun rahi hoon.

ARABIC + URDU
Har dialogue line ke andar Arabic ko { } mein likhein. Braces ke andar Arabic voice chalegi; braces ke bahar selected Urdu/Hindi dialogue voice chalegi.
Example:
Aaj ka hamara topic hai {الصَّبْرُ جَمِيلٌ} aur iska matlab hai sabr khoobsurat hai.

SUBTITLE TXT KAISE BANAYEIN
• Dialogue TXT se alag ek Subtitle TXT file banayein.
• Subtitle ki pehli non-empty line, Dialogue ki pehli non-empty line se match hoti hai; doosri se doosri, isi tarah.
• Har dialogue ke liye ek subtitle line rakhein. Male/Female speaker labels subtitle file mein likhne ki zaroorat nahi.
• Kisi dialogue par caption hide karna ho to us line ki jagah "-" ya "blank" likhein. Ye placeholder count hoga lekin video par caption box nahi dikhega.
• IMPORTANT: Subtitle file mein khaali/empty line mat chhodein. Python file reader empty lines remove karta hai, jis se aage ke captions galat dialogue par shift ho sakte hain. "-" placeholder use karein.
Example (Dialogue ki 4 lines):
Assalamualaikum, aap kaise hain?
Main theek hoon.
Aaj ka topic Arabic hai.
Ji, shuru kijiye.

Matching Subtitle TXT:
नमस्कार, आप कैसे हैं?
मैं ठीक हूँ।
-
जी, शुरू कीजिए।

Subtitle optional hai. File skip karne par captions nahi dikhenge. Caption text video ke scene par display hota hai.

SCENE IMAGE FILE NAME KAISE RAKHEIN
• Optional scene pictures connected Assets/scenes/ folder mein rakhein.
• File name dialogue line number ke mutabiq ho: pehla dialogue = 1, doosra = 2, teesra = 3.
• Supported names: 1.png, 2.jpg, 03.webp, scene_4.png, img05.jpeg.
• Supported extensions: .png, .jpg, .jpeg, .webp.
• Search priority: 1 / 01 / 001, phir scene_1 / scene_01, phir img1 / img01 / img001; har name ke liye PNG, JPG, JPEG, WEBP check hote hain.
• Example: dialogue line 1 ke liye 1.png; line 2 ke liye 2.png; line 3 ke liye 3.jpg.
• Same line number ki multiple images rakhne se code ki pehli matching file use hogi.

DEFAULT IMAGE KYA HOGA?
• Agar matching scene image nahi mile, default background.png aur Male/Female character PNGs use honge. Scene image optional hai.
• Character/background files Assets ke root mein rakhein; scene-specific pictures Assets/scenes/ mein.
DEFAULT CARTOON FILES (Assets root):
m_speaking_1.png, m_speaking_2.png, m_listening.png,
f_speaking_1.png, f_speaking_2.png, f_listening.png,
background.png.

SETTINGS & ASSETS
Hindi/Urdu language aur starting speaker select karein. Optional music: Assets/bgm/my_music.mp3.
OUTPUT: MP4 video.""",
        """KYA BANATA HAI
Auto Detect Script MP3 har non-empty line ki language khud pehchaan kar us line ka audio banata hai. Sirf TXT input support hai.

TXT KAISE LIKHEIN
• Har line mein ek language ya ek clear sentence rakhein.
• Hindi Devanagari mein, Urdu Urdu script mein, Arabic Arabic script mein aur English Roman letters mein likhein.
• Is option mein { } braces lagane ki zaroorat nahi. Language automatic detect hoti hai.
• Ek line mein kai languages mix karne se detection expected result na de sakta hai; behtar hai language-wise alag lines rakhein.

CODE KE DETECTION RULES
• Devanagari letters milne par Hindi.
• Latin letters Arabic letters se zyada hon to English.
• Urdu ke khaas letters/words milne par Urdu.
• Baaki Arabic-script text ko Arabic maana jata hai.
• Script ke current rule ke mutabiq Hindi aur Urdu lines Female voice, jabki Arabic aur English lines Male voice mapping use karti hain.

ENGINE
Sirf Online Edge TTS use hota hai. Internet connection zaroori hai.

EXAMPLE
आज मौसम बहुत अच्छा है।
آج موسم بہت اچھا ہے۔
السلام عليكم ورحمة الله وبركاته
Today we will start the lesson.

Output MP3 hoga. Optional background music: Assets/bgm/bg_music.mp3.""",
        """KYA BANATA HAI
Hindi Script MP3 poori Hindi TXT file ko ek selected Hindi voice mein MP3 banata hai.

TXT FILE KAISE LIKHEIN
• Hindi ko Devanagari mein likhein.
• Har line ya paragraph normal sentence ki tarah likh sakte hain.
• Is option mein Male/Female alternation nahi hota; selected voice poori file padhti hai.
• Ye Hindi-specific tool hai; Urdu/Arabic ke liye Pro Urdu ya Auto Detect option use karein.

OPTIONS
• Online: 8 Edge Hindi voice styles mein se select karein.
• Sirf Online Edge TTS voices available hain.
• Speed: 4 speed options.
• Echo: 4 echo effects.
• Background Music: Agar bg_music.mp3 Assets/bgm mein ho to 3 volume levels select kar sakte hain.

EXAMPLE
नमस्कार दोस्तों।
आज हम एक नई कहानी सुनेंगे।
इस कहानी से हमें बहुत अच्छी सीख मिलेगी।

Output MP3 file Outputs mein save hogi.""",
        """KYA BANATA HAI
Pro Urdu MP3 Urdu aur Arabic ko ek hi TXT file mein alag-alag voice engines se read karke MP3 banata hai.

SABSE IMPORTANT FORMULA
• Braces { } ke bahar ka text Urdu voice mein padha jayega.
• Braces { } ke andar ka text Arabic voice mein padha jayega.
• Arabic text ko harakat ke saath likh sakte hain.
• Braces ke andar sirf Arabic rakhein; braces ko delete na karein.

EXAMPLE TXT
السلام علیکم دوستو، آج ہم ایک اہم بات سیکھیں گے۔
{بِسْمِ اللَّهِ الرَّحْمَٰنِ الرَّحِيمِ}
یہ ایک خوبصورت دعا ہے۔
{رَبِّ زِدْنِي عِلْمًا}
اس دعا کا مطلب ہے کہ اے میرے رب، میرے علم میں اضافہ فرما۔

VOICE MODE
Female select karne par Urdu ke liye Uzma PK aur Arabic ke liye Zariyah SA profile use hoti hai.
Male select karne par Urdu ke liye Asad PK aur Arabic ke liye Hamed SA profile use hoti hai.

IMPORTANT
Ye line-by-line Male/Female alternation nahi karta. Aap ek hi Male ya Female profile select karte hain; braces sirf Urdu/Arabic language switch karte hain.
Output MP3 hoga. Optional background music: Assets/bgm/bg_music.mp3.""",
        """KYA BANATA HAI
Male Female MP3 dialogue TXT ko alternating Male aur Female voices mein MP3 banata hai.

DIALOGUE FILE KA RULE
Har non-empty line ek speaker ka dialogue hai. Speaker names likhne ki zaroorat nahi.
• Start Voice Male: Line 1 Male, Line 2 Female, Line 3 Male, Line 4 Female…
• Start Voice Female: Line 1 Female, Line 2 Male, Line 3 Female, Line 4 Male…
• Empty/blank lines skip hoti hain; agla non-empty line agle speaker ko milega.

EXAMPLE (Start Voice Male)
Assalamualaikum, aap kaise hain?
Wa alaikum assalam, main theek hoon.
Aaj hum Arabic ka ek jumla bhi seekhenge {السَّلَامُ عَلَيْكُمْ}
Ji, iska matlab hai aap par salamati ho.

ARABIC FORMULA
{Arabic text} ke andar Arabic voice use hoti hai. Braces ke bahar selected dialogue speaker ki Urdu/Hindi voice use hoti hai. Is tarah Arabic phrase bhi usi line ke Male ya Female profile se match hota hai.

LANGUAGE
Urdu select karne par Asad (Male) / Uzma (Female); Hindi select karne par Madhur (Male) / Swara (Female) profiles use hoti hain. Start Voice se pehla speaker choose karein.

FILE & OUTPUT
TXT ya PDF select karein. Har dialogue ko alag line par rakhein. Optional music: Assets/bgm/my_music.mp3. Output MP3 hoga."""
    )

    private val fullManualGuide = """NICE SCRIPT PLAYER – HINGLISH USER MANUAL

1) TXT FILE BANANE KA BASIC TAREEQA
Phone ke kisi text editor mein plain text file banayein aur UTF-8 encoding mein save karein. Urdu, Arabic, Hindi ya English jis script ki zaroorat ho, usi language mein text type/paste karein. File ko Assets folder mein rakhein ya app ke file picker se select karein. Jis tool mein line-wise dialogue rule hai, wahan har speaker ka dialogue alag line par rakhein.

2) SUBTITLE TXT FILE – BOOK READER AUR CARTOON TALKING
Subtitle ek alag TXT file hoti hai; speech/dialogue TXT se mix nahi karni. Subtitle ki first non-empty line, speech/dialogue ki first non-empty line ke saath match hoti hai; second line second ke saath, aur isi tarah.
• Har speech/dialogue line ke liye subtitle ki ek line rakhein.
• Caption hide karna ho to us position par "-" ya "blank" likhein. Placeholder line count hota hai magar caption box nahi dikhta.
• Empty/blank lines mat chhodein: Python reader empty lines remove karta hai, isliye captions aage shift ho sakte hain.
• Subtitle file mein extra lines ka use nahi hota; speech lines se kam captions hon to remaining scenes par caption nahi aata.
Example:
Speech/dialogue file:
Hello dosto.
Aaj hum shuru karte hain.
Shukriya.

Subtitle file:
नमस्कार दोस्तों।
-
धन्यवाद।

3) SCENE IMAGE FILE NAMES – BOOK READER AUR CARTOON TALKING
Scene images optional hoti hain. Inhe connected Assets/scenes/ folder ke andar rakhein. Har image ka filename us speech/dialogue line ke number se match hona chahiye:
• Line 1: 1.png
• Line 2: 2.png
• Line 3: 3.jpg
Supported extensions: .png, .jpg, .jpeg, .webp.
Code filename formats is order mein check karta hai: number (1), 2-digit (01), 3-digit (001), scene_number (scene_1, scene_01), phir img_number (img1, img01, img001). Har filename format ke liye extension priority PNG, JPG, JPEG, WEBP hai. Pehli matching image use hogi.
• Example: Assets/scenes/1.png, Assets/scenes/2.jpg, Assets/scenes/scene_03.webp.
• Ek hi line ke liye ek hi image rakhein taaki confusion na ho.
DEFAULT IMAGE: Agar kisi line ki matching scene image nahi milti, to default background.png aur character PNGs se scene banta hai. Isliye har line ke liye alag scene image dena zaroori nahi. Character/background images Assets ke root mein rahengi; scene images sirf Assets/scenes/ mein.
Book Reader default files: male_1.png, male_2.png, female_1.png, female_2.png, background.png.
Cartoon Talking default files: m_speaking_1.png, m_speaking_2.png, m_listening.png, f_speaking_1.png, f_speaking_2.png, f_listening.png, background.png.

4) ARABIC + URDU KA COMMON FORMULA
Book Reader, Cartoon Talking, Pro Urdu aur Male Female MP3 ke Python code mein {Arabic text} ko Arabic segment maana jata hai. Braces ke bahar ka text Urdu segment hota hai (Hindi-selected profile mein uska Hindi voice counterpart). Example:
Aaj hum dua padhenge {رَبِّ زِدْنِي عِلْمًا} aur phir uska matlab samjhenge.
Braces ko exactly { aur } rakhein. Auto Detect tool mein braces ki zaroorat nahi; woh har line ki language detect karta hai.

5) KAUN SA TOOL KAB USE KAREIN?
• Book Reader: ek selected narrator poori story ki har non-empty line padhta hai aur talking-character MP4 banata hai.
• Cartoon Talking: har non-empty dialogue line par Male/Female alternate; character animation ke saath MP4.
• Auto Detect Script MP3: har line ki Hindi/Urdu/Arabic/English language detect karke MP3; TXT input aur Online Edge TTS.
• Hindi Script MP3: selected Hindi voice poori TXT file padhti hai; speed, echo aur optional music.
• Pro Urdu MP3: ek selected Male/Female profile; {Arabic} ke andar Arabic voice, bahar Urdu voice.
• Male Female MP3: har non-empty line par Male/Female alternate; TXT input; {Arabic} se usi speaker profile ki Arabic voice.

6) LINE COUNT KA RULE
Blank lines ignore hoti hain. Alternation wale tools (Cartoon Talking aur Male Female MP3) mein sirf non-empty lines count hoti hain. Speaker labels jaise MALE: ya FEMALE: likhne ki zaroorat nahi; app line order aur Start Voice setting se speaker decide karta hai.

7) ONLINE TTS
Sabhi TTS tools Edge TTS ke online voices use karte hain. Internet connection zaroori hai.

8) OUTPUT
Generated MP3/MP4 files app ke Outputs folder mein banti hain aur app unhe save/open karne ka option dikhata hai.

NOTE
Language detection aur voice assignment Python script ke current rules par based hain. Ek line mein multiple languages mix karne ke bajaye language-wise alag lines rakhein, khaaskar Auto Detect mein."""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        isLightTheme = prefs.getBoolean("light_theme", false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
            window.isStatusBarContrastEnforced = false
        }
        buildScreen()
        refreshFolderStatus()

    }

    private fun buildScreen() {
        // One-screen dashboard: script cards first, supporting tools grouped
        // into clear sections below. The content expands to use the screen.
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(if (isLightTheme) 0xFFF3F6FA.toInt() else 0xFF081322.toInt())
            setPadding(dashboardDp(14), dashboardDp(9), dashboardDp(14), dashboardDp(8))
        }
        dashboardPage = page
        page.setOnApplyWindowInsetsListener { view, insets ->
            val left: Int
            val top: Int
            val right: Int
            val bottom: Int
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val safe = insets.getInsets(
                    android.view.WindowInsets.Type.systemBars() or
                        android.view.WindowInsets.Type.displayCutout()
                )
                left = safe.left
                top = safe.top
                right = safe.right
                bottom = safe.bottom
            } else {
                @Suppress("DEPRECATION")
                run {
                    left = insets.systemWindowInsetLeft
                    top = insets.systemWindowInsetTop
                    right = insets.systemWindowInsetRight
                    bottom = insets.systemWindowInsetBottom
                }
            }
            view.setPadding(
                left + dashboardDp(14),
                top + dashboardDp(9),
                right + dashboardDp(14),
                bottom + dashboardDp(8)
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                android.view.WindowInsets.CONSUMED
            } else {
                @Suppress("DEPRECATION")
                insets.consumeSystemWindowInsets()
            }
        }
        window.decorView.systemUiVisibility =
            android.view.View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                android.view.View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                android.view.View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                if (isLightTheme) {
                    android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or
                        android.view.View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
                } else 0
        applySystemBarTheme()

        // Retain internal status targets used by background task callbacks.
        // The compact home row no longer displays separate status cards.
        folderStatus = TextView(this)
        ttsStatus = TextView(this)

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dashboardDp(12), dashboardDp(12), dashboardDp(12), dashboardDp(11))
            background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(0xFF124B68.toInt(), 0xFF176B70.toInt(), 0xFF303E78.toInt())
            ).apply { cornerRadius = dashboardDp(18).toFloat() }
        }
        val headerTop = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        headerTop.addView(TextView(this).apply {
            text = "NICE SCRIPT PLAYER"
            textSize = 21f
            letterSpacing = 0.025f
            gravity = Gravity.CENTER_VERTICAL
            typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
            setTextColor(0xFFFFFFFF.toInt())
            maxLines = 1
        }, LinearLayout.LayoutParams(0, -2, 1f))
        themeButton = TextView(this).apply {
            text = if (isLightTheme) "☀️ LIGHT" else "🌙 DARK"
            textSize = 11f
            gravity = Gravity.CENTER
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(0xFFFFFFFF.toInt())
            setPadding(dashboardDp(9), dashboardDp(7), dashboardDp(9), dashboardDp(7))
            background = rounded(0x44334455, 12f, 0x88FFFFFF.toInt())
            isClickable = true
            isFocusable = true
            setOnClickListener {
                isLightTheme = !isLightTheme
                prefs.edit().putBoolean("light_theme", isLightTheme).apply()
                applyDashboardTheme()
            }
        }
        headerTop.addView(themeButton, LinearLayout.LayoutParams(-2, -2))
        header.addView(headerTop, LinearLayout.LayoutParams(-1, -2))
        header.addView(TextView(this).apply {
            text = "CREATE  •  SPEAK  •  SHARE"
            textSize = 10f
            letterSpacing = 0.16f
            gravity = Gravity.CENTER
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(0xFFB9F5E9.toInt())
            setPadding(0, dashboardDp(3), 0, 0)
        })
        page.addView(header, LinearLayout.LayoutParams(-1, dashboardDp(68)))

        page.addView(TextView(this).apply {
            text = "SCRIPT TOOLS"
            textSize = 12f
            letterSpacing = 0.15f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(0xFF65E0CF.toInt())
            setPadding(dashboardDp(3), dashboardDp(5), 0, dashboardDp(7))
        })

        val icons = listOf("📖", "🎭", "🔎", "🇮🇳", "🎙️", "👥")
        val descriptions = listOf(
            "Book narration",
            "Talking cartoon video",
            "Auto language detection",
            "Hindi to MP3",
            "Urdu audio",
            "Male + Female dialogue"
        )
        val colors = intArrayOf(
            0xFF173B58.toInt(), 0xFF49345F.toInt(),
            0xFF244C62.toInt(), 0xFF59452C.toInt(),
            0xFF1F5360.toInt(), 0xFF493B68.toInt()
        )
        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        for (rowIndex in 0 until 3) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            for (columnIndex in 0 until 2) {
                val index = rowIndex * 2 + columnIndex
                val item = sections[index]
                val tool = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    setPadding(dashboardDp(6), dashboardDp(6), dashboardDp(6), dashboardDp(6))
                    background = rounded(colors[index], 16f, 0xFF55718E.toInt())
                    isClickable = true
                    isFocusable = true
                    setOnClickListener { openScriptDialog(index) }
                }
                tool.addView(TextView(this).apply {
                    text = icons[index]
                    textSize = 24f
                    gravity = Gravity.CENTER
                    setPadding(0, 0, 0, dashboardDp(3))
                })
                tool.addView(TextView(this).apply {
                    text = item.first
                    textSize = 13f
                    gravity = Gravity.CENTER
                    typeface = android.graphics.Typeface.DEFAULT_BOLD
                    setTextColor(0xFFFFFFFF.toInt())
                    maxLines = 2
                })
                tool.addView(TextView(this).apply {
                    text = descriptions[index]
                    textSize = 10f
                    gravity = Gravity.CENTER
                    setTextColor(0xFFD3E2F1.toInt())
                    setPadding(0, dashboardDp(2), 0, 0)
                    maxLines = 1
                })
                row.addView(tool, LinearLayout.LayoutParams(0, dashboardDp(91), 1f).apply {
                    if (columnIndex == 0) rightMargin = dashboardDp(6) else leftMargin = dashboardDp(6)
                })
            }
            grid.addView(row, LinearLayout.LayoutParams(-1, -2).apply {
                bottomMargin = dashboardDp(7)
            })
        }
        page.addView(grid, LinearLayout.LayoutParams(-1, -2))

        page.addView(TextView(this).apply {
            text = "OTHER TOOLS"
            textSize = 12f
            letterSpacing = 0.15f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(0xFFFFC66D.toInt())
            setPadding(dashboardDp(3), dashboardDp(3), 0, dashboardDp(6))
        })

        // Four compact, equally weighted controls stay on one horizontal line.
        val otherTools = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        var runningEyeIcon: TextView? = null
        fun addOtherTool(icon: String, label: String, bg: Int, stroke: Int, action: () -> Unit) {
            val tile = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dashboardDp(2), dashboardDp(7), dashboardDp(2), dashboardDp(7))
                background = rounded(bg, 13f, stroke)
                isClickable = true
                isFocusable = true
                setOnClickListener { action() }
                val iconView = TextView(this@MainActivity).apply {
                    text = icon
                    textSize = 17f
                    gravity = Gravity.CENTER
                    setTextColor(0xFFFFFFFF.toInt())
                }
                if (label == "RUNNING") runningEyeIcon = iconView
                addView(iconView)
                addView(TextView(this@MainActivity).apply {
                    text = label
                    textSize = 9f
                    gravity = Gravity.CENTER
                    typeface = android.graphics.Typeface.DEFAULT_BOLD
                    setTextColor(0xFFFFFFFF.toInt())
                    maxLines = 1
                    includeFontPadding = false
                }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dashboardDp(3) })
            }
            otherTools.addView(tile, LinearLayout.LayoutParams(0, dashboardDp(57), 1f).apply {
                if (otherTools.childCount > 0) leftMargin = dashboardDp(4)
                if (otherTools.childCount < 3) rightMargin = dashboardDp(4)
            })
        }

        addOtherTool("📂", "CONNECT", 0xFF493A2B.toInt(), 0xFF987044.toInt()) {
            openFolderPicker()
        }
        addOtherTool("♫", "EDGE TTS", 0xFF302D58.toInt(), 0xFF7569B5.toInt()) {
            showTtsDialog()
        }
        addOtherTool("📘", "MANUAL", 0xFF18354B.toInt(), 0xFF2A7180.toInt()) {
            showManualGuide()
        }
        addOtherTool("◉", "RUNNING", 0xFF174638.toInt(), 0xFF32866A.toInt()) {
            val dialog = terminalDialog
            if (dialog != null) {
                if (dialog.isShowing) {
                    dialog.dismiss()
                    runningEyeIcon?.text = "⊘"
                } else {
                    dialog.show()
                    runningEyeIcon?.text = "◉"
                }
            } else {
                android.widget.Toast.makeText(this, "No running task yet.", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
        page.addView(otherTools, LinearLayout.LayoutParams(-1, dashboardDp(57)))



        val footerPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dashboardDp(12), dashboardDp(8), dashboardDp(12), dashboardDp(8))
            background = rounded(0xFF102B3D.toInt(), 16f, 0xFF24576A.toInt())
        }
        footerPanel.addView(TextView(this).apply {
            text = "YOUR WORDS. YOUR VOICE. YOUR STORIES."
            textSize = 11f
            letterSpacing = 0.08f
            gravity = Gravity.CENTER
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(0xFFB9F5E9.toInt())
        })
        footerPanel.addView(TextView(this    // Scale dashboard-only spacing and fixed tile heights on compact phones.
    // System-bar insets remain measured in real pixels and are never scaled.
    private fun dashboardDp(value: Int): Int {
        val density = resources.displayMetrics.density
        val screenHeightDp = resources.displayMetrics.heightPixels / density
        val estimatedUsableHeightDp = screenHeightDp - 96f
        val scale = (estimatedUsableHeightDp / 540f).coerceIn(0.78f, 1f)
        return (value * density * scale + 0.5f).toInt()
    }

).apply {
            text = "NICE SCRIPT PLAYER"
            textSize = 9f
            letterSpacing = 0.18f
            gravity = Gravity.CENTER
            setTextColor(0xFF8FAFC2.toInt())
            setPadding(0, dashboardDp(5), 0, 0)
        })
        page.addView(footerPanel, LinearLayout.LayoutParams(-1, 0, 1f).apply {
            topMargin = dashboardDp(8)
        })

        setContentView(page)
        page.requestApplyInsets()
    }

    private fun applySystemBarTheme() {
        val barColor = if (isLightTheme) 0xFFF3F6FA.toInt() else 0xFF081322.toInt()
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
            window.isStatusBarContrastEnforced = false
        }
        var flags = android.view.View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            android.view.View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            android.view.View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        if (isLightTheme) {
            flags = flags or android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or
                android.view.View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        }
        window.decorView.systemUiVisibility = flags
        dashboardPage?.setBackgroundColor(barColor)
    }

    private fun applyDashboardTheme() {
        applySystemBarTheme()
        themeButton?.text = if (isLightTheme) "☀️ LIGHT" else "🌙 DARK"
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density + 0.5f).toInt()

    private fun rounded(color: Int, radius: Float, stroke: Int? = null): android.graphics.drawable.GradientDrawable =
        android.graphics.drawable.GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius.toInt()).toFloat()
            stroke?.let { setStroke(dp(1), it) }
        }

    private fun cardContainer() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(17), dp(17), dp(17), dp(16))
        background = rounded(0xFF151F32.toInt(), 20f, 0xFF253650.toInt())
    }

    private fun sectionEyebrow(value: String) = TextView(this).apply {
        text = value
        textSize = 10f
        letterSpacing = 0.15f
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        setTextColor(0xFF65D6C4.toInt())
    }

    private fun matchWrap() = LinearLayout.LayoutParams(-1, -2)

    private fun spacedParams(bottom: Int) = LinearLayout.LayoutParams(-1, -2).apply {
        bottomMargin = dp(bottom)
    }

    private fun showTtsDialog() {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 12, 36, 4)
        }
        val textInput = EditText(this).apply {
            hint = "Type Urdu text to test"
            setText("السلام علیکم، یہ ٹیکسٹ ٹو اسپیچ ٹیسٹ ہے۔")
            minLines = 2
        }
        panel.addView(textInput)
        panel.addView(TextView(this).apply { text = "Online voice" })
        val voiceGroup = RadioGroup(this).apply {
            orientation = RadioGroup.HORIZONTAL
        }
        voiceGroup.addView(RadioButton(this).apply { text = "Uzma (Female)"; id = 11; isChecked = true })
        voiceGroup.addView(RadioButton(this).apply { text = "Asad (Male)"; id = 12 })
        panel.addView(voiceGroup)

        AlertDialog.Builder(this)
            .setTitle("TTS Test")
            .setView(panel)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Generate & Play", null)
            .create().also { dialog ->
                dialog.setOnShowListener {
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        val phrase = textInput.text.toString().trim()
                        if (phrase.isEmpty()) {
                            textInput.error = "Enter text first"
                            return@setOnClickListener
                        }
                        val voice = if (voiceGroup.checkedRadioButtonId == 12) "asad" else "uzma"
                        dialog.dismiss()
                        generateAndPlayTts(phrase, voice)
                    }
                }
                dialog.show()
            }
    }

    /**
     * Starts Chaquopy once and installs the FFmpeg subprocess adapter before
     * any Python feature is called.
     */
    private fun ensurePythonRuntime() {
        if (!Python.isStarted()) {
            Python.start(AndroidPlatform(applicationContext))
        }
        Python.getInstance()
            .getModule("android_ffmpeg")
            .callAttr("install", AndroidFfmpegBridge())
    }

    private fun generateAndPlayTts(phrase: String, voice: String) {
        ttsStatus.text = "Generating Online TTS ($voice)…"
        Thread {
            try {
                val output = File(cacheDir, "tts_online.mp3")
                ensurePythonRuntime()
                val result = Python.getInstance().getModule("tts_service")
                    .callAttr("synthesize_online", phrase, voice, output.absolutePath)
                    .toBoolean()
                if (!result) throw IllegalStateException("Edge TTS did not create an audio file")
                runOnUiThread {
                    ttsStatus.text = "TTS generated successfully. Playing audio…"
                    playAudio(output)
                }
            } catch (error: Exception) {
                runOnUiThread {
                    ttsStatus.text = "TTS failed: ${error.message ?: error.javaClass.simpleName}"
                }
            }
        }.start()
    }

    private fun playAudio(file: File) {
        try {
            player?.release()
            player = MediaPlayer().apply {
                setDataSource(this@MainActivity, Uri.fromFile(file))
                setOnCompletionListener {
                    it.release()
                    if (player === it) player = null
                    ttsStatus.text = "TTS test complete."
                }
                setOnErrorListener { mp, what, extra ->
                    mp.release()
                    player = null
                    ttsStatus.text = "Audio playback failed ($what/$extra)"
                    true
                }
                prepare()
                start()
            }
        } catch (error: Exception) {
            ttsStatus.text = "Playback failed: ${error.message}"
        }
    }

    override fun onResume() {
        super.onResume()
        refreshFolderStatus()
    }

    private fun openFolderPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(intent, folderPicker)
    }

    @Deprecated("Deprecated by platform API; retained for broad Android compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == txtFilePicker) {
            activeInputBridge?.onTxtFilePicked(if (resultCode == RESULT_OK) data?.data else null)
            return
        }
        if (requestCode == bgmFilePicker) {
            val uri = if (resultCode == RESULT_OK) data?.data else null
            selectedBgmUri = uri
            bgmPickerLatch?.countDown()
            return
        }
        if (requestCode != folderPicker || resultCode != RESULT_OK) return
        val parentUri: Uri = data?.data ?: return
        val flags = data.flags and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        try {
            contentResolver.takePersistableUriPermission(parentUri, flags)
            val selected = DocumentFile.fromTreeUri(this, parentUri)
                ?: throw IllegalStateException("Selected folder cannot be opened.")
            // Original Assets connection flow: select Assets itself, or its parent.
            val assetsFolder = if (selected.name.equals("Assets", ignoreCase = true)) {
                selected
            } else {
                selected.findFile("Assets")?.takeIf { it.isDirectory }
                    ?: selected.createDirectory("Assets")
                    ?: throw IllegalStateException("Could not create Assets folder in selected location.")
            }
            prefs.edit()
                .putString("assets_tree_uri", parentUri.toString())
                .putBoolean("assets_is_root", selected.name.equals("Assets", ignoreCase = true))
                .apply()
            refreshFolderStatus()
            android.widget.Toast.makeText(this, "Connected: Assets folder ready", android.widget.Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            folderStatus.text = "Storage connection failed: ${e.message}"
            AlertDialog.Builder(this).setTitle("Storage connection failed")
                .setMessage(e.message ?: "Unable to connect storage folder.")
                .setPositiveButton("OK", null).show()
        }
    }

    
    private fun findOrCreateChildDirectory(parent: DocumentFile, name: String): DocumentFile {
        return parent.findFile(name)?.takeIf { it.isDirectory }
            ?: parent.createDirectory(name)
            ?: throw IllegalStateException("Cannot create folder: $name")
    }

    private fun resolveConnectedRoot(): DocumentFile? {
        val saved = prefs.getString("assets_tree_uri", null) ?: return null
        return try {
            DocumentFile.fromTreeUri(this, Uri.parse(saved))
        } catch (_: Exception) { null }
    }

    private fun resolveConnectedAssets(create: Boolean = false): DocumentFile? {
        val root = resolveConnectedRoot() ?: return null
        if (prefs.getBoolean("assets_is_root", false)) return root
        return root.findFile("Assets")?.takeIf { it.isDirectory }
            ?: if (create) root.createDirectory("Assets") else null
    }

    private fun refreshFolderStatus() {
        val root = resolveConnectedRoot()
        val assets = resolveConnectedAssets(false)
        folderStatus.text = if (root == null || assets == null) "Storage folder: Not connected"
            else "Assets folder: Connected: ${assets.name}"
    }

    private fun showManualGuide() {
        val guideText = TextView(this).apply {
            text = fullManualGuide
            textSize = 14f
            setTextColor(0xFF202A36.toInt())
            setBackgroundColor(0xFFFFFFFF.toInt())
            setTextIsSelectable(true)
            setPadding(dp(18), dp(14), dp(18), dp(18))
        }
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            setBackgroundColor(0xFFFFFFFF.toInt())
            addView(guideText)
        }
        AlertDialog.Builder(this)
            .setTitle("Hinglish User Manual")
            .setView(scroll)
            .setPositiveButton("CLOSE", null)
            .show()
    }

    private fun openScriptDialog(index: Int) {
        val ids = listOf("book_reader", "cartoon_talking", "auto_detect_script_mp3",
            "hindi_script_mp3", "pro_urdu_mp3", "male_female_mp3")
        val item = sections[index]
        AlertDialog.Builder(this)
            .setTitle(item.first + " – Guide")
            .setMessage(scriptGuides[index])
            .setNegativeButton("CANCEL", null)
            .setNeutralButton("FULL MANUAL") { _, _ -> showManualGuide() }
            .setPositiveButton("START") { _, _ -> executeScript(ids[index], item.first, "[]") }
            .show()
    }

    private fun executeScript(id: String, title: String, inputs: String) {
        folderStatus.text = "$title: Starting background processing…"
        showLiveTerminal(title)
        appendTerminal("\n[START] $title\n")
        try {
            ScriptProcessingService.start(this)
        } catch (e: Exception) {
            folderStatus.text = "$title: Background service failed"
            AlertDialog.Builder(this).setTitle("Background processing unavailable").setMessage(e.message ?: "Cannot start service").setPositiveButton("OK", null).show()
            return
        }
        Thread {
            var processingSuccess = false
            // Keep the selected SAF Assets folder available through the save stage.
            // Null means no external Assets folder is connected.
            var assetsDoc: DocumentFile? = null
            val externalWorkspaceCopies = mutableListOf<File>()
            var selectedBgmApplied = false
            try {
                setTerminalStage("Preparing Python runtime")
                ScriptProcessingService.update(applicationContext, "$title: Preparing Python runtime…")
                ensurePythonRuntime()
                appendTerminal("[OK] Python runtime ready.\n")
                setTerminalStage("Reading Assets")
                ScriptProcessingService.update(applicationContext, "$title: Reading Assets…")
                val workspace = File(filesDir, "script-work/$id")
                // Keep the temp directory: Pro Urdu MP3 stores completed TTS
                // segments here so a failed run can resume without regenerating
                // audio. Refresh all other workspace data on each new run.
                workspace.mkdirs()
                workspace.listFiles()
                    ?.filter { it.name != "temp" }
                    ?.forEach { it.deleteRecursively() }
                val assetsDir = File(workspace, "assets").apply { mkdirs() }
                File(workspace, "temp").mkdirs()

                // External Assets are optional for scripts that only use online TTS.
                // Do not block every script when the user has not connected a folder.
                val treeUri = prefs.getString("assets_tree_uri", null)
                if (treeUri.isNullOrBlank()) {
                    appendTerminal("[ASSETS] No external folder connected; using APK-bundled assets.\n")
                } else {
                    try {
                        val tree = DocumentFile.fromTreeUri(this, Uri.parse(treeUri))
                            ?: throw IllegalStateException("Saved storage folder cannot be opened.")
                        assetsDoc = resolveConnectedAssets(false)
                            ?: throw IllegalStateException("Download/Nice Script Player/assets folder missing.")
                        val needsSceneImages = id == "book_read1.py" || id == "cartoon_talking.py"
                        if (needsSceneImages) {
                            appendTerminal("[ASSETS] This video script supports optional custom scene images. Checking scenes/ only…\n")
                            copySceneImagesIfNeeded(assetsDoc!!, File(workspace, "assets"), externalWorkspaceCopies) { name ->
                                appendTerminal("[ASSET] $name\n")
                            }
                        } else {
                            appendTerminal("[ASSETS] This script does not use external scene images; no external files copied.\n")
                        }
                        appendTerminal("[ASSETS] Selective external asset check complete.\n")
                    } catch (assetError: Exception) {
                        appendTerminal("[ASSETS WARNING] ${assetError.message ?: assetError.javaClass.simpleName} External files unavailable; continuing with bundled assets.\n")
                    }
                }
                appendTerminal("[ASSETS] Checking bundled files…\n")
                val bundledAssetCount = copyBundledAssetsIfMissing(workspace)
                appendTerminal("[BUILT-IN ASSETS] Added $bundledAssetCount missing APK asset(s); external files kept when present.\n")
                assetsDir.mkdirs()
                prepareBackgroundMusic(workspace)
                // Ask before generation so the selected track replaces the default
                // BGM source; never layer a second track onto an already-mixed output.
                setTerminalStage("Choose background music or keep default")
                val selectedMusicUri = requestBackgroundMusic()
                if (selectedMusicUri != null) {
                    val selectedMusicSource = copySelectedBackgroundMusic(selectedMusicUri, workspace)
                    val selectedMusic = normalizeBackgroundMusicToMp3(selectedMusicSource, workspace)
                    val bgmDir = File(workspace, "assets/bgm").apply { mkdirs() }
                    listOf("bg_music.mp3", "my_music.mp3").forEach { alias ->
                        File(bgmDir, alias).delete()
                        selectedMusic.copyTo(File(bgmDir, alias), overwrite = true)
                    }
                    selectedBgmApplied = true
                    appendTerminal("[BGM] Selected track converted to MP3 and applied to both script music names. It will loop for the full script.\\n")
                } else {
                    appendTerminal("[BGM] Using default background music, if available.\\n")
                }
                setTerminalStage("Starting script")
                ScriptProcessingService.update(applicationContext, "$title: Starting script…")
                if (id == "pro_urdu_mp3" && assetsDoc == null) {
                    throw IllegalStateException("Pro Urdu MP3 ke liye pehle external Assets folder connect karein. Audio chunks direct Assets/temp/Pro Urdu MP3 mein save honge.")
                }
                appendTerminal("[PYTHON] Calling $id.main()…\n")
                setTerminalStage("Generating output")
                val result = JSONObject(Python.getInstance().getModule("script_runner")
                    .callAttr("run_script", id, inputs, workspace.absolutePath,
                        AndroidInputBridge(this, workspace, {
                            val picker = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                                addCategory(Intent.CATEGORY_OPENABLE)
                                type = "text/plain"
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
                            }
                            startActivityForResult(picker, txtFilePicker)
                        }, { chunk -> appendTerminal(chunk) }, assetsDoc).also { activeInputBridge = it }).toString())
                activeInputBridge = null
                appendTerminal("[PYTHON] Script returned. Processing result…\n")
                processingSuccess = result.optBoolean("success")
                val outputs = result.optJSONArray("outputs") ?: JSONArray()
                val outputDir = File(workspace, "outputs")
                val savedMedia = arrayListOf<Pair<String, Uri>>()
                var outputSaveCompleted = false
                if (result.optBoolean("success") && outputDir.exists()) {
                    setTerminalStage("Saving output files")
                    ScriptProcessingService.update(applicationContext, "$title: Saving output files…")
                    val externalAssets = assetsDoc
                    if (externalAssets != null) {
                        val connectedRoot = resolveConnectedRoot() ?: error("Connected Nice Script Player folder is no longer accessible.")
                        val target = findOrCreateChildDirectory(connectedRoot, "outputs")
                        var copiedCount = 0
                        var deletedCount = 0
                        var failedAndDeletedCount = 0
                        outputDir.listFiles()?.filter { it.isFile }?.forEach { file ->
                            var verifiedDoc: DocumentFile? = null
                            val delaysMs = longArrayOf(0L, 2000L, 4000L, 8000L, 15000L)
                            for (attempt in 1..5) {
                                try {
                                    target.findFile(file.name)?.delete()
                                    val doc = target.createFile(mediaMimeType(file.name), file.name)
                                        ?: error("Cannot create external file")
                                    contentResolver.openOutputStream(doc.uri)?.use { out ->
                                        FileInputStream(file).use { input -> input.copyTo(out) }
                                        out.flush()
                                    } ?: error("Cannot open external output stream")
                                    if (doc.length() != file.length() || doc.length() <= 0L) {
                                        error("External copy size verification failed")
                                    }
                                    verifiedDoc = doc
                                    appendTerminal("[SAVE] ${file.name}: copy verified on attempt ${attempt}/5.\\n")
                                    break
                                } catch (copyError: Exception) {
                                    target.findFile(file.name)?.delete()
                                    appendTerminal("[SAVE RETRY] ${file.name}: attempt ${attempt}/5 failed — ${copyError.message ?: "copy error"}.\\n")
                                    if (attempt < 5) {
                                        try { Thread.sleep(delaysMs[attempt]) } catch (_: InterruptedException) {
                                            Thread.currentThread().interrupt()
                                            break
                                        }
                                    }
                                }
                            }
                            if (verifiedDoc != null) {
                                savedMedia.add(file.name to verifiedDoc!!.uri)
                                if (file.delete()) deletedCount++
                                else appendTerminal("[SAVE WARNING] External copy verified, but private file could not be deleted: ${file.name}\\n")
                                copiedCount++
                            } else {
                                // User preference: discard the private output after five failed external-copy attempts.
                                if (file.delete()) failedAndDeletedCount++
                                appendTerminal("[SAVE FAILED] ${file.name}: all 5 attempts failed. Private copy ${if (file.exists()) "could not be deleted" else "deleted"}; generate the audio again.\\n")
                            }
                        }
                        // Compare against the original output list: successfully saved
                        // files are deleted from the private output directory immediately.
                        val expectedOutputCount = outputs.length()
                        outputSaveCompleted = expectedOutputCount > 0 && copiedCount == expectedOutputCount
                        appendTerminal("[SAVE SUMMARY] External copies verified: ${copiedCount}; private copies deleted after success: ${deletedCount}; private copies deleted after 5 failed attempts: ${failedAndDeletedCount}.\\n")
                        if (!outputSaveCompleted) {
                            appendTerminal("[ASSET CLEANUP] Skipped: at least one output was not verified in external storage; temporary inputs are preserved for retry.\\n")
                        }
                    } else {
                        // Private storage is the completed destination when no SAF folder is connected.
                        outputSaveCompleted = (outputDir.listFiles()?.any { it.isFile } == true)
                        appendTerminal("[SAVE] No external Assets folder connected. Files kept in app storage: ${outputDir.absolutePath}\\n")
                    }
                }
                if (result.optBoolean("success") && outputSaveCompleted) {
                    cleanupExternalWorkspaceCopies(workspace, externalWorkspaceCopies, selectedBgmApplied)
                }
                val message = buildString {
                    append(result.optString("stdout"))
                    if (!result.optBoolean("success")) append("\\nERROR: ").append(result.optString("error"))
                    if (outputs.length() > 0) {
                        append("\\n\\nSaved outputs:")
                        for (i in 0 until outputs.length()) append("\\n").append(outputs.optString(i))
                    }
                }
                runOnUiThread {
                    folderStatus.text = "$title: " + if (result.optBoolean("success")) "Finished" else "Failed"
                    terminalStatus?.text = if (result.optBoolean("success")) "● COMPLETED" else "● FAILED"
                    if (result.optBoolean("success") && savedMedia.isNotEmpty()) {
                        showMediaOutputsDialog("$title Complete", savedMedia, message)
                    } else {
                        showCopyableLog("$title Result", message.ifBlank { "No console output." })
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    folderStatus.text = "$title: Failed"
                    terminalStatus?.text = "● FAILED"
                    appendTerminal("[FATAL] ${e.stackTraceToString()}\n")
                    showCopyableLog("$title Error", e.stackTraceToString())
                }
            } finally {
                ScriptProcessingService.finish(applicationContext, processingSuccess)
            }
        }.start()
    }

    /**
     * After a script succeeds, let the user optionally pick a soundtrack.
     * The worker waits while Android shows the document picker on the UI thread.
     */
    private fun requestBackgroundMusic(): Uri? {
        val latch = CountDownLatch(1)
        selectedBgmUri = null
        bgmPickerLatch = latch
        runOnUiThread {
            AlertDialog.Builder(this)
                .setTitle("Add Background Music?")
                .setMessage("Choose one background track for this script. It replaces the default music and repeats throughout the complete script. Tap SKIP to use the bundled default track.")
                .setNegativeButton("SKIP") { _, _ -> latch.countDown() }
                .setPositiveButton("CHOOSE MUSIC") { _, _ ->
                    val picker = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "audio/*"
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
                    }
                    startActivityForResult(picker, bgmFilePicker)
                }
                .setOnCancelListener { latch.countDown() }
                .show()
        }
        latch.await(10, TimeUnit.MINUTES)
        bgmPickerLatch = null
        return selectedBgmUri
    }

    private fun copySelectedBackgroundMusic(uri: Uri, workspace: File): File {
        val folder = File(workspace, "selected_bgm").apply { mkdirs() }
        val displayName = contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            } ?: "background_music.mp3"
        val extension = displayName.substringAfterLast('.', "mp3").lowercase()
            .filter { it.isLetterOrDigit() }.ifBlank { "mp3" }
        val target = File(folder, "selected_background_music.$extension")
        contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(target).use { output -> input.copyTo(output) }
        } ?: error("Cannot read the selected background music file.")
        if (!target.isFile || target.length() == 0L) error("Selected background music file is empty.")
        return target
    }

    private fun ffmpegQuote(file: File): String =
        "'" + file.absolutePath.replace("'", "'\\''") + "'"

    private fun normalizeBackgroundMusicToMp3(source: File, workspace: File): File {
        val output = File(workspace, "selected_bgm/normalized_background_music.mp3")
        output.parentFile?.mkdirs()
        output.delete()

        // Keep MP3 selections byte-for-byte identical to the chosen source.
        // This avoids changing its loudness or encoding before the scripts apply
        // their exact same BGM volume, loop, and mixing settings as bundled music.
        if (source.extension.equals("mp3", ignoreCase = true)) {
            source.copyTo(output, overwrite = true)
            if (!output.isFile || output.length() <= 0L) {
                throw IllegalStateException("Selected background music could not be copied.")
            }
            return output
        }

        // Other supported formats are converted only for the scripts' MP3
        // filename contract; no loudness normalization or gain is applied.
        val command = "-y -i ${ffmpegQuote(source)} -vn -c:a libmp3lame -q:a 2 -ar 44100 -ac 2 ${ffmpegQuote(output)}"
        val session = FFmpegKit.execute(command)
        if (!ReturnCode.isSuccess(session.returnCode) || !output.isFile || output.length() <= 0L) {
            throw IllegalStateException("Selected background music could not be converted to MP3.")
        }
        return output
    }

    /**
     * Mixes the chosen track quietly under the original narration.
     * Original generated file is preserved; the mixed copy gets _with_music suffix.
     */
    private fun mixBackgroundMusic(source: File, music: File, destination: File): Boolean {
        val audioFilter = "[0:a]volume=1.0[voice];[1:a]volume=0.18[music];[voice][music]amix=inputs=2:duration=first:dropout_transition=2[mixed]"
        val command = if (source.extension.equals("mp4", true)) {
            "-y -i ${ffmpegQuote(source)} -stream_loop -1 -i ${ffmpegQuote(music)} " +
                "-filter_complex \"$audioFilter\" -map 0:v:0 -map \"[mixed]\" " +
                "-c:v copy -c:a aac -b:a 192k -shortest -movflags +faststart ${ffmpegQuote(destination)}"
        } else {
            "-y -i ${ffmpegQuote(source)} -stream_loop -1 -i ${ffmpegQuote(music)} " +
                "-filter_complex \"$audioFilter\" -map \"[mixed]\" -c:a libmp3lame -q:a 2 " +
                "-shortest ${ffmpegQuote(destination)}"
        }
        return try {
            val session = FFmpegKit.execute(command)
            ReturnCode.isSuccess(session.returnCode) && destination.isFile && destination.length() > 0L
        } catch (error: Exception) {
            appendTerminal("[BGM ERROR] ${error.message ?: error.javaClass.simpleName}\\n")
            false
        }
    }

    private fun mediaMimeType(fileName: String): String = when (fileName.substringAfterLast('.', "").lowercase()) {
        "mp3" -> "audio/mpeg"
        "wav" -> "audio/wav"
        "m4a" -> "audio/mp4"
        "aac" -> "audio/aac"
        "ogg", "opus" -> "audio/ogg"
        "flac" -> "audio/flac"
        "mp4", "m4v" -> "video/mp4"
        "mkv" -> "video/x-matroska"
        "webm" -> "video/webm"
        "3gp" -> "video/3gpp"
        "avi" -> "video/x-msvideo"
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "pdf" -> "application/pdf"
        "txt" -> "text/plain"
        else -> "*/*"
    }

    private fun showMediaOutputsDialog(
        title: String,
        files: List<Pair<String, Uri>>,
        logText: String
    ) {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(4))
            setBackgroundColor(0xFF101827.toInt())
        }
        panel.addView(TextView(this).apply {
            text = "Your files are ready. Tap a file to open it in a compatible player."
            textSize = 14f
            setTextColor(0xFFE6EDF7.toInt())
            setPadding(0, 0, 0, dp(12))
        })
        files.forEach { (name, uri) ->
            val mime = mediaMimeType(name)
            val action = when {
                mime.startsWith("audio/") -> "▶  PLAY AUDIO"
                mime.startsWith("video/") -> "▶  PLAY VIDEO"
                else -> "↗  OPEN FILE"
            }
            panel.addView(Button(this).apply {
                text = "$action\n$name"
                isAllCaps = false
                textSize = 13f
                setTextColor(0xFFF4F7FC.toInt())
                background = rounded(0xFF263B59.toInt(), 13f, 0xFF3B587D.toInt())
                setPadding(dp(12), dp(8), dp(12), dp(8))
                setOnClickListener { openGeneratedFile(uri, mime) }
            }, LinearLayout.LayoutParams(-1, dp(58)).apply {
                bottomMargin = dp(9)
            })
        }
        AlertDialog.Builder(this)
            .setTitle("✓  $title")
            .setView(panel)
            .setNeutralButton("VIEW LOG") { _, _ ->
                showCopyableLog("$title Log", logText.ifBlank { "No console output." })
            }
            .setPositiveButton("DONE", null)
            .show()
    }

    private fun openGeneratedFile(uri: Uri, mime: String) {
        try {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(intent, "Open with"))
        } catch (error: Exception) {
            AlertDialog.Builder(this)
                .setTitle("No compatible app found")
                .setMessage("Install a media player that supports this file type.\n\n${error.message ?: ""}")
                .setPositiveButton("OK", null)
                .show()
        }
    }

    private fun showLiveTerminal(title: String) {
        val screen = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(16))
            setBackgroundColor(0xFF0B111B.toInt())
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val heading = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        heading.addView(TextView(this).apply {
            text = "LIVE PROCESSING"
            textSize = 11f
            letterSpacing = 0.14f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(0xFF65D6C4.toInt())
        })
        heading.addView(TextView(this).apply {
            text = title
            textSize = 19f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(0xFFF1F5FC.toInt())
            setPadding(0, dp(3), 0, 0)
        })
        header.addView(heading, LinearLayout.LayoutParams(0, -2, 1f))
        val hide = Button(this).apply {
            text = "HIDE"
            isAllCaps = false
            textSize = 12f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(0xFF65D6C4.toInt())
            background = rounded(0xFF1B2A3E.toInt(), 12f)
            setPadding(dp(12), 0, dp(12), 0)
            setOnClickListener { terminalDialog?.dismiss() }
        }
        header.addView(hide, LinearLayout.LayoutParams(-2, dp(42)).apply {
            marginEnd = dp(6)
        })
        val close = Button(this).apply {
            text = "CLOSE  ✕"
            isAllCaps = false
            textSize = 12f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(0xFFFFFFFF.toInt())
            background = rounded(0xFF9B3F50.toInt(), 12f)
            setPadding(dp(10), 0, dp(10), 0)
            setOnClickListener {
                terminalDialog?.dismiss()
                terminalDialog = null
                terminalText = null
                terminalStatus = null
                terminalScroll = null
            }
        }
        header.addView(close, LinearLayout.LayoutParams(-2, dp(42)))
        screen.addView(header)

        terminalStatus = TextView(this).apply {
            text = "● RUNNING  |  Preparing…"
            textSize = 12f
            setTextColor(0xFF7CFC9A.toInt())
            setPadding(0, dp(12), 0, dp(10))
        }
        screen.addView(terminalStatus)

        terminalText = TextView(this).apply {
            text = "Nice Script Player Terminal\n> Initializing…\n"
            textSize = 12f
            typeface = android.graphics.Typeface.MONOSPACE
            setTextColor(0xFFE6EDF3.toInt())
            setTextIsSelectable(true)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = rounded(0xFF111C2B.toInt(), 14f, 0xFF253650.toInt())
        }
        terminalScroll = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            addView(terminalText, android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ))
        }
        screen.addView(terminalScroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        ).apply { topMargin = dp(4) })

        terminalDialog = AlertDialog.Builder(this)
            .setView(screen)
            .create()
        terminalDialog?.setOnShowListener {
            terminalDialog?.window?.apply {
                setBackgroundDrawableResource(android.R.color.transparent)
                setDimAmount(0.72f)
                setLayout(
                    (resources.displayMetrics.widthPixels * 0.94).toInt(),
                    (resources.displayMetrics.heightPixels * 0.78).toInt()
                )
            }
        }
        terminalDialog?.show()
    }

    private fun setTerminalStage(stage: String) {
        runOnUiThread { terminalStatus?.text = "● RUNNING  |  $stage" }
        appendTerminal("\n[$stage]\n")
    }

    private fun appendTerminal(text: String) {
        runOnUiThread {
            val view = terminalText ?: return@runOnUiThread
            view.append(text)
            if (view.length() > 120000) {
                view.text = view.text.subSequence(view.length() - 90000, view.length())
            }
            terminalScroll?.post { terminalScroll?.fullScroll(ScrollView.FOCUS_DOWN) }
        }
    }

    private fun showCopyableLog(title: String, logText: String) {
        val fullLog = logText.ifBlank { "No error details available." }
        AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(fullLog)
            .setNeutralButton("Copy TXT") { _, _ ->
                val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("$title log", fullLog))
                android.widget.Toast.makeText(this, "Log copied. Paste it into a TXT file.", android.widget.Toast.LENGTH_LONG).show()
            }
            .setPositiveButton("OK", null)
            .show()
    }

    /**
     * Original Python scripts expect BGM under workspace/assets/bgm, while users
     * naturally place music in phone Assets/bgm. Normalize both layouts and
     * provide the two filenames used by the original scripts.
     */
    private fun prepareBackgroundMusic(workspace: File) {
        val canonical = File(workspace, "assets/bgm")
        canonical.mkdirs()
        val candidates = listOf(
            File(workspace, "bgm"),
            File(workspace, "BGM"),
            File(workspace, "assets/BGM"),
            File(workspace, "assets/bgm")
        )
        val musicFiles = candidates
            .filter { it.isDirectory }
            .flatMap { it.listFiles()?.filter { file ->
                file.isFile && file.extension.equals("mp3", ignoreCase = true)
            } ?: emptyList() }
            .distinctBy { it.absolutePath }
            .sortedBy { it.name.lowercase() }

        musicFiles.forEach { source ->
            val target = File(canonical, source.name)
            if (source.absolutePath != target.absolutePath) {
                source.copyTo(target, overwrite = true)
            }
        }

        val available = canonical.listFiles()?.filter {
            it.isFile && it.extension.equals("mp3", ignoreCase = true)
        }?.sortedBy { it.name.lowercase() }.orEmpty()
        val defaultMusic = available.firstOrNull()
        if (defaultMusic != null) {
            listOf("bg_music.mp3", "my_music.mp3").forEach { expectedName ->
                val expected = File(canonical, expectedName)
                if (!expected.isFile) defaultMusic.copyTo(expected, overwrite = false)
            }
        }
    }

    /**
     * Copy APK-packaged files into the script workspace only when the external
     * Assets tree did not provide a usable file at the same relative path.
     * Files in app/src/main/assets stay at the Assets root (no extra folder).
     */
    private fun copyBundledAssetsIfMissing(destination: File): Int {
        fun copyPath(assetPath: String): Int {
            val children = assets.list(assetPath) ?: emptyArray()
            if (children.isNotEmpty()) {
                File(destination, assetPath).mkdirs()
                return children.sumOf { child ->
                    copyPath(if (assetPath.isEmpty()) child else "$assetPath/$child")
                }
            }

            val target = File(destination, assetPath)
            if (target.isFile && target.length() > 0L) return 0

            return try {
                target.parentFile?.mkdirs()
                assets.open(assetPath).use { input ->
                    FileOutputStream(target).use { output -> input.copyTo(output) }
                }
                1
            } catch (_: java.io.IOException) {
                target.mkdirs()
                0
            }
        }

        return (assets.list("") ?: emptyArray()).sumOf { copyPath(it) }
    }

    /**
     * Remove only files copied from user-selected/external storage after a successful
     * output save. APK-bundled assets are restored if an external scene/BGM file had
     * temporarily replaced a bundled file. Never touch the connected external folder.
     */
    private fun cleanupExternalWorkspaceCopies(
        workspace: File,
        copiedExternalFiles: List<File>,
        selectedBgmApplied: Boolean
    ) {
        var deletedCount = 0
        copiedExternalFiles.distinct().forEach { file ->
            if (file.exists() && file.isFile && file.delete()) deletedCount++
        }

        // The picker copy and its normalized derivative are temporary workspace data.
        if (selectedBgmApplied) {
            val selectedBgmDir = File(workspace, "selected_bgm")
            if (selectedBgmDir.exists()) selectedBgmDir.deleteRecursively()

            // The selected track temporarily replaces these bundled aliases.
            val bgmDir = File(workspace, "assets/bgm")
            listOf("bg_music.mp3", "my_music.mp3").forEach { alias ->
                File(bgmDir, alias).delete()
            }
        }

        // Recreate any APK-bundled files that were temporarily shadowed by external files.
        val restoredBundled = copyBundledAssetsIfMissing(workspace)
        appendTerminal("[ASSET CLEANUP] Removed $deletedCount external workspace file(s); restored $restoredBundled bundled asset(s). External originals were not changed.\\n")
    }

    private fun copySceneImagesIfNeeded(
        assetsRoot: DocumentFile,
        destinationAssets: File,
        copiedExternalFiles: MutableList<File>,
        onFileCopied: (String) -> Unit = {}
    ) {
        val scenesFolder = assetsRoot.findFile("scenes")
        if (scenesFolder == null || !scenesFolder.isDirectory) {
            onFileCopied("No external scenes/ folder; using bundled/default scenes.")
            return
        }
        val destination = File(destinationAssets, "scenes").apply { mkdirs() }
        val allowedExtensions = setOf("png", "jpg", "jpeg", "webp")
        scenesFolder.listFiles().forEach { file ->
            if (!file.isFile) return@forEach
            val name = file.name ?: return@forEach
            val extension = name.substringAfterLast('.', "").lowercase()
            if (extension !in allowedExtensions) {
                onFileCopied("Skipped non-image scene file: $name")
                return@forEach
            }
            contentResolver.openInputStream(file.uri)?.use { input ->
                val target = File(destination, name)
                FileOutputStream(target).use { output -> input.copyTo(output) }
                copiedExternalFiles.add(target)
                onFileCopied("Scene image: $name (${target.length() / 1024} KB)")
            }
        }
    }


    override fun onDestroy() {
        player?.release()
        player = null
        super.onDestroy()
    }
}
