package com.mlmvpn.scanner.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.ui.graphics.vector.ImageVector

// =================================================================================================
// The changelog, as data.
//
// Round 31: MMA's releases from 1.4.3 on are listed; «آپدیت» shows them (UpdateHubScreen).
// MMA: the original's 5,000 lines of MLM VPN release notes are in CHANGELOG.md at the repository
// root (history up to 1.2.45). This file now carries MMA's own releases only.
//
// Adding a release means adding a ChangelogVersion at the TOP of each list. Both lists carry the
// same versions -- the Persian one is what almost every user sees, and the English one is not a
// fallback for missing entries, it is the same content for an English device.
// =================================================================================================

/** One line item: what changed, and enough of why to be worth reading. */
data class ChangelogItem(
    val title: String,
    val description: String,
    val icon: ImageVector,
)

/** One release, newest first. */
data class ChangelogVersion(
    val versionTitle: String,
    val items: List<ChangelogItem>,
)

/** Every release, in the language the app is running in. */
fun changelogVersions(isFa: Boolean): List<ChangelogVersion> =
    if (isFa) {
        listOf(
            ChangelogVersion(
                "نسخه 1.5.4",
                listOf(
                    ChangelogItem("بهبود بازیابی آرگو", "بازیابی‌های هم‌زمان محدود شدند، پس از بازگشت شبکه وضعیت صفحه به‌روز می‌شود و برای بی‌پاسخی کوتاه، قطع و اتصال دوباره دیرتر انجام می‌شود.", Icons.Default.Sync),
                    ChangelogItem("بررسی اشتراک هات‌اسپات", "راه‌اندازی رله هماهنگ شد و بسته بودن درگاه به جای وضعیت آماده نشان داده می‌شود؛ اشتراک بدون روت همچنان به تنظیم پروکسی در دستگاه دوم نیاز دارد.", Icons.Default.Wifi),
                    ChangelogItem("انیمیشن ورود تازه", "ورود Gold Night از نو با ستاره‌ها، مدارهای طلایی و شکل‌گیری سپر طراحی شده است.", Icons.Default.AutoAwesome),
                    ChangelogItem("تست فقط کانفیگ‌های تازه", "بعد از دریافت و در حالت تست‌نشده فقط کانفیگ‌هایی بررسی می‌شوند که قبلاً نتیجه نگرفته‌اند؛ تست دوباره جداست.", Icons.Default.Check),
                    ChangelogItem("منابع عمومی تلگرام", "لینک پست و پیش‌نمایش به نام کانال تبدیل می‌شود؛ علاوه بر صفحهٔ جدید تا دو صفحهٔ قدیمی هم برای کانفیگ بررسی می‌شوند. منابع خصوصی یا بدون پیش‌نمایش عمومی به حساب تلگرام نیاز دارند.", Icons.Default.Link),
                    ChangelogItem("صفحهٔ اصلی هم زنده شد", "قبلاً فقط نوار پایین حرکت داشت. حالا دور دکمهٔ اتصال یک دنباله‌دار نور می‌چرخد (سبز وقتی وصلی) و جرقه‌ها دورش می‌گردند، روی نقشه شهرها نبض دارند و بعد از اتصال یک مسیر سبز با نورِ روان رویش کشیده می‌شود، روی کارت‌ها برق ملایمی رد می‌شود، کارت‌ها و کاشی‌ها با باز شدن صفحه پشت سر هم بالا می‌آیند، عددها با تغییر می‌غلتند و لوگو و برنامهٔ فعال نفس می‌کشند.", Icons.Default.AutoAwesome),
                    ChangelogItem("نورِ دور دکمه و ستاره‌های پس‌زمینه پررنگ‌تر", "حلقهٔ نور دور دکمهٔ اتصال حالا دو دنباله‌دارِ درخشان با هالهٔ پهن دارد و هشت جرقه دورش می‌چرخند. ستاره‌های پس‌زمینه دو برابر، بزرگ‌تر و روشن‌ترند، یک‌سومشان طلایی و درخشان‌اند و آرام بالا می‌روند؛ هر چهار ثانیه یک شهاب رد می‌شود و نقطه‌های نقشه هم پررنگ‌تر نبض می‌زنند.", Icons.Default.AutoAwesome),
                )
            ),
            ChangelogVersion(
                "نسخه 1.5.3",
                listOf(
                    ChangelogItem("تلاش برای کاهش قطع‌و‌وصل آرگو", "نگهبان عمومی با دو جواب کُند پشت سر هم کل اتصال آرگو را قطع و دوباره وصل می‌کرد. حالا آرگو خودش نشست را نگه می‌دارد: هر دقیقه پیام نگه‌دارنده، بررسی سلامت هر ۳۰ ثانیه با دو مقصد، و فقط بعد از حدود ۹۰ ثانیه بی‌جوابی واقعی، نشست تازه روی همان سرور. بعد از قطع شبکه هم نشست تازه می‌گیرد، نه نشست تاریخ‌گذشته.", Icons.Default.Sync),
                    ChangelogItem("گزارش آرگو با ساعت و دکمهٔ کپی", "هر قطعی با ساعت و علتش در گزارش آرگو ثبت می‌شود و با «کپی کل گزارش» می‌شود فرستاد.", Icons.Default.ContentCopy),
                    ChangelogItem("تعویض خودکار سرور فقط برای کانفیگ‌های V2Ray", "اگر «تعویض خودکار» روشن بود، اتصال آرگو و روش‌های دیگر را هم با یک کانفیگ V2Ray عوض می‌کرد؛ دیگر نه.", Icons.Default.SwapHoriz),
                    ChangelogItem("ردیف‌های به‌هم‌ریخته درست شد", "وقتی مقدار ردیف بلند بود (مثل آدرس IPv6 در جف و سایفون) عنوان حرف‌به‌حرف زیر هم می‌افتاد. حالا عنوان همیشه جای خودش را دارد و مقدار در دو خط جا می‌شود.", Icons.Default.FormatAlignRight),
                )
            ),
            ChangelogVersion(
                "نسخه 1.5.2",
                listOf(
                    ChangelogItem("نوار پایین زنده", "هالهٔ نور با حرکت فنری زیر بخشی که در آن هستی می‌لغزد، برق نرمی از روی شیشهٔ نوار رد می‌شود و ذرات طلایی آرام در آن شناورند.", Icons.Default.AutoAwesome),
                    ChangelogItem("دکمهٔ خانهٔ تازه", "حلقهٔ طلایی چرخان با جرقه‌ای که دورش می‌گردد و هالهٔ نفس‌کشنده؛ موقع اتصال تند می‌چرخد و موج می‌دهد، وقتی وصل شد سبز می‌شود و موج‌های سبز آرام می‌فرستد. موشک منتظر لمس، آرام شناور است.", Icons.Default.RocketLaunch),
                    ChangelogItem("پس‌زمینهٔ صفحهٔ اصلی", "هاله‌ها نفس می‌کشند، خط‌های طلایی آرام موج برمی‌دارند و نوری رویشان می‌دود، و گاهی شهابی رد می‌شود.", Icons.Default.Star),
                    ChangelogItem("روان‌تر از قبل", "صفحهٔ اصلی دیگر برای هر فریم انیمیشن از نو ساخته نمی‌شود؛ فقط نقاشی‌اش تازه می‌شود. حرکت‌ها نرم‌تر و مصرف باتری کمتر است.", Icons.Default.Speed),
                )
            ),
            ChangelogVersion(
                "نسخه 1.5.1",
                listOf(
                    ChangelogItem("همهٔ برنامه‌ها مثل آرگو", "صفحهٔ همهٔ روش‌ها حالا یک شکل و یک ترتیب دارد: اول دکمهٔ اتصال، بعد شمار کانفیگ‌ها و وضعیتشان، بعد وضعیت اتصال با سرعت لحظه‌ای و جمع آپلود و دانلود، بعد نمودار زنده، بعد تنظیمات و آخر لیست کانفیگ‌ها.", Icons.Default.Dashboard),
                    ChangelogItem("نمودار زندهٔ آپلود و دانلود", "در صفحهٔ هر روش، نمودار یک دقیقهٔ آخر که هر ثانیه نرم جلو می‌رود؛ بین صفحه‌ها از نو شروع نمی‌شود.", Icons.Default.ShowChart),
                    ChangelogItem("انیمیشن‌های نرم", "پس‌زمینهٔ زنده و آرام، دکمهٔ اتصال با موج و تپش، فشردن دکمه‌ها و کارت‌ها با واکنش فنری، و باز شدن هر برنامه با ورود نرم.", Icons.Default.AutoAwesome),
                    ChangelogItem("تست‌های خراب حذف شد", "هفت تستی که همیشه رد می‌شد برداشته شد.", Icons.Default.Build),
                )
            ),
            ChangelogVersion(
                "نسخه 1.5.0",
                listOf(
                    ChangelogItem("ظاهر تازه: «شب طلایی»", "همان طرحی که انتخاب کردی: پس‌زمینهٔ مشکی، کارت‌های شیشه‌ای با لبهٔ طلایی و دکمه‌های طلایی، در همهٔ صفحه‌ها.", Icons.Default.Palette),
                    ChangelogItem("صفحهٔ اصلی از نو", "حلقهٔ طلایی اتصال روی نقشهٔ نقطه‌ای دنیا، نوار وضعیت با آی‌پی، سرعت زنده و مصرف، چهار عدد (پینگ، زمان اتصال، کانفیگ سالم، روش‌ها)، بهترین روش‌های این شبکه، اتصال هوشمند، و نوار پایین با VPNها، ابزارها، کانفیگ‌ها و تنظیمات.", Icons.Default.Home),
                    ChangelogItem("لوگوی تازه", "سپر طلایی با حرف M؛ روی آیکون برنامه هم.", Icons.Default.Shield),
                    ChangelogItem("انیمیشن ورود تازه", "ستاره‌ها، خط‌های طلایی، موج‌های نور و سپری که خودش را می‌کشد؛ هم‌رنگ خود برنامه.", Icons.Default.AutoAwesome),
                    ChangelogItem("کانال رسمی تلگرام", "دکمهٔ تلگرام بالای صفحهٔ اصلی مستقیم کانال رسمی (@official_mma) را باز می‌کند؛ برای اطلاعیه‌ها و آپدیت‌ها عضو شو.", Icons.Default.Campaign),
                )
            ),
            ChangelogVersion(
                "نسخه 1.4.9",
                listOf(
                    ChangelogItem("همهٔ صفحه‌ها هم‌رنگ و خوانا", "نوشته‌هایی که رنگشان به پس‌زمینه نزدیک بود حالا سفید و خوانا هستند. صفحه‌های روش‌ها با همان ظاهر Nova صفحهٔ اصلی کشیده می‌شوند.", Icons.Default.Palette),
                    ChangelogItem("«کانفیگز» از نو، با کنترل کامل", "۳۴ فهرست گیت‌هاب و ۲۷ کانال تلگرام. گرفتن کانفیگ فقط از یک منبع، انتخاب نوع‌هایی که تست شوند، تعداد هر دور و تعداد هم‌زمان، تست خودکار، تست دوباره (تست‌نشده‌ها، سالم‌ها، خراب‌ها)، فیلتر نوع/وضعیت/منبع/کشور، مرتب‌سازی، و کپی، اشتراک، تست و حذف همان چیزی که فیلترها نشان می‌دهند.", Icons.Default.Tune),
                    ChangelogItem("آرگو با صفحهٔ تازه", "گوی زندهٔ وضعیت، شمار پل‌ها و فالکن‌ها، فیلترها، کلید برای هر منبع و ۷ کانال تازهٔ پل و فالکن. پل‌هایی که در کانال‌های «کانفیگز» پیدا شوند هم به آرگو می‌رسند.", Icons.Default.Hub),
                    ChangelogItem("اتصال هوشمند روی صفحهٔ اصلی", "یک لمس روی نوار «اتصال هوشمند» روشی را که روی همین شبکه کار کرده برمی‌گرداند؛ نگه داشتن، صفحهٔ کاملش را باز می‌کند.", Icons.Default.AutoAwesome),
                    ChangelogItem("«درباره» ساده شد", "بخش سازنده و مجوز برداشته شد. نام کاربری پروکسی اشتراک LAN حالا «mma» است.", Icons.Default.Info),
                )
            ),
            ChangelogVersion(
                "نسخه 1.4.8",
                listOf(
                    ChangelogItem("علت اصلی وصل نشدن پیدا و رفع شد", "در تست واقعی روی اندروید معلوم شد هستهٔ Xray روی اندروید ۱۱ و بالاتر اصلاً بالا نمی‌آمد: برای تونل دنبال اسم آزاد می‌گشت و اندروید اجازهٔ دیدن فهرست شبکه‌ها را نمی‌دهد. همین یک خطا Outline، اتصال سریع، کانفیگ‌های V2Ray، NPV و بقیهٔ روش‌های Xray را با تونل VPN از کار انداخته بود.", Icons.Default.Build),
                    ChangelogItem("برنامهٔ تازه: «کانفیگز»", "کانفیگ رایگان برای همهٔ روش‌ها از ۱۲ فهرست گیت‌هاب و ۱۲ کانال تلگرام؛ هر کانفیگ با هستهٔ واقعی تست می‌شود. منبع خودت را (کانال تلگرام یا لینک فایل گیت‌هاب) اضافه کن؛ اتصال، کپی، افزودن به فهرست V2Ray و حذف خراب‌ها. سالم‌ها خودکار به «اتصال سریع» و «هیستریا ۲» می‌رسند.", Icons.Default.Layers),
                    ChangelogItem("اتصال سریع درست شد", "مسابقهٔ سرورها همهٔ کانفیگ‌ها را با هم در یک پروسه اجرا می‌کرد و یک کانفیگ خراب همه را با هم از کار می‌انداخت؛ برای همین با وجود سرورهای کم‌پینگ وصل نمی‌شد. حالا ده‌تا‌ده‌تا تست می‌شوند و تستی که قربانی کانفیگ دیگری شده دوباره انجام می‌شود.", Icons.Default.Bolt),
                    ChangelogItem("هیستریا ۲: فهرست تازه", "فهرست OpenRay اضافه شد (در تست واقعی ۲۰ از ۴۰ سرورش کار کرد، در برابر ۶ از ۴۰ فهرست قبلی) و اول همان امتحان می‌شود.", Icons.Default.NetworkWifi),
                    ChangelogItem("Outline: سرورهای سالم دیگر رد نمی‌شوند", "قبلاً قبل از این‌که سرور واقعاً امتحان شود، تمام‌شدن اتصال قبلی را «خرابی» این سرور حساب می‌کرد و سه سرور سالم را در کسری از ثانیه رد می‌کرد. دو فهرست مرده (Epodonios و EbraSha) هم با فهرست‌های زنده عوض شدند.", Icons.Default.Dns),
                    ChangelogItem("زوم فقط با لمس", "دکمه‌های + و − حذف شدند؛ با دو انگشت زوم کن، دو بار زدن اندازه را عادی می‌کند. حالا زوم از روی سیاره‌ها هم کار می‌کند و چرخاندن آسمان دیگر سیاره را وصل نمی‌کند.", Icons.Default.ZoomIn),
                    ChangelogItem("«آپدیت» تغییرات را نشان می‌دهد", "در همین صفحه فهرست تغییرات نسخهٔ تازه و نسخهٔ نصب‌شده دیده می‌شود.", Icons.Default.SystemUpdate),
                )
            ),
            ChangelogVersion(
                "نسخه 1.4.7",
                listOf(
                    ChangelogItem("نوار وضعیت و اعلان زنده", "روش متصل، آی‌پی خروجی، سرعت لحظه‌ای و جمع مصرف بالای «مدار» و در نوتیفیکیشن، با دکمهٔ قطع.", Icons.Default.Speed),
                    ChangelogItem("صفحهٔ کامل برای هیستریا ۲، مستقیم و هوشمند", "گوی وضعیت، مراحل، سریع‌ترین سرورها و گزارش هر روش با دکمهٔ کپی.", Icons.Default.Dashboard),
                    ChangelogItem("رفع وصل نشدن", "هیستریا ۲، اتصال مستقیم و Outline: «ناموفق» ماندهٔ قبلی، DNSهای سنجیده‌شده، و رفتن به سرور بعدی.", Icons.Default.Build),
                )
            ),
            ChangelogVersion(
                "نسخه 1.4.6",
                listOf(
                    ChangelogItem("سیاره‌های نام‌دار", "سیاره‌ها بزرگ‌تر شدند و نام دارند؛ زدن صفحه را باز می‌کند و نگه داشتن وصل می‌کند.", Icons.Default.Public),
                    ChangelogItem("شروع تازه: «پیدایش»", "انیمیشن آغاز برنامه عوض شد.", Icons.Default.AutoAwesome),
                )
            ),
            ChangelogVersion(
                "نسخه 1.4.5",
                listOf(
                    ChangelogItem("بدون نیاز به وارد کردن چیزی", "هیچ روشی آی‌پی یا کانفیگ نمی‌خواهد؛ روش‌هایی که سرور عمومی نداشتند حذف شدند.", Icons.Default.DoneAll),
                    ChangelogItem("خانهٔ «مدار»", "صفحهٔ اصلی تازه: روش‌ها به شکل سیاره‌ها دور هسته.", Icons.Default.Public),
                )
            ),
            ChangelogVersion(
                "نسخه 1.4.4",
                listOf(
                    ChangelogItem("طراحی «نوا»", "رنگ‌ها و اجزای تازه برای همهٔ صفحه‌ها.", Icons.Default.Palette),
                    ChangelogItem("لنترن برگشت", "به‌صورت بستهٔ جدا از استور «آپدیت».", Icons.Default.Lightbulb),
                )
            ),
            ChangelogVersion(
                "نسخه 1.4.3",
                listOf(
                    ChangelogItem("استور «آپدیت»", "هر هسته جدا به‌روز می‌شود و برنامه با وصلهٔ کوچک، نه دانلود کامل.", Icons.Default.SystemUpdate),
                )
            ),
            ChangelogVersion(
                "نسخه 1.0.0",
                listOf(
                    ChangelogItem(
                        "MMA",
                        "نخستین نسخهٔ MMA.",
                        Icons.Default.NewReleases
                    ),
                    ChangelogItem(
                        "پیام‌رسان «گره» حذف شد",
                        "فورک تلگرام، هستهٔ Rust گره، کاشی، ویجت و همهٔ پیوندهایش از برنامه بیرون رفت. برنامه سبک‌تر است و مجوزهای میکروفون، بلوتوث و دوربینِ تلگرام را دیگر نمی‌خواهد.",
                        Icons.Default.Delete
                    ),
                    ChangelogItem(
                        "استور حذف شد",
                        "هیچ موتور، ورکر یا فایل داده‌ای در زمان اجرا از کانال سازندهٔ اصلی یا گیت‌هاب دانلود نمی‌شود؛ هر چه داخل APK است همان اجرا می‌شود.",
                        Icons.Default.Block
                    ),
                    ChangelogItem(
                        "به‌روزرسانی داخلی خاموش",
                        "تا وقتی مخزن به‌روزرسانی خودتان را در app/build.gradle (UPDATE_REPO) نگذارید، برنامه دنبال نسخهٔ تازه نمی‌گردد.",
                        Icons.Default.SystemUpdate
                    ),
                )
            ),
        )
    } else {
        listOf(
            ChangelogVersion(
                "Version 1.5.4",
                listOf(
                    ChangelogItem("Argo recovery improvements", "Concurrent recoveries are limited, the screen updates when the network returns, and brief probe failures are less likely to trigger a reconnect.", Icons.Default.Sync),
                    ChangelogItem("Hotspot sharing checks", "Relay startup is synchronized and a closed sharing port no longer appears ready; rootless sharing still requires a proxy on the second device.", Icons.Default.Wifi),
                    ChangelogItem("A new opening animation", "Gold Night opens with a new constellation, orbiting gold light and a forming shield.", Icons.Default.AutoAwesome),
                    ChangelogItem("Test only new configs", "After fetching and in untested-only mode, only configs without a previous result are checked; retesting is separate.", Icons.Default.Check),
                    ChangelogItem("Public Telegram sources", "Post and preview links are normalized to the channel, and up to two older preview pages are scanned. Private sources or sources without a public preview require a Telegram account.", Icons.Default.Link),
                    ChangelogItem("The home page itself is alive", "Before, only the bottom bar moved. Now a comet of light circles the connect ring (green when connected) with orbiting sparks, cities pulse on the map with a green route once connected, a soft sheen crosses the cards, cards and tiles rise in when the page opens, figures roll when they change, and the logo and the active app breathe.", Icons.Default.AutoAwesome),
                    ChangelogItem("A bolder ring light and brighter background stars", "The ring around the connect button now carries two glowing comets with a wide halo and eight orbiting sparks. The background has twice the stars, larger and brighter, a third of them glowing gold and slowly drifting up; a shooting star crosses every four seconds and the map dots pulse more strongly.", Icons.Default.AutoAwesome),
                )
            ),
            ChangelogVersion(
                "Version 1.5.3",
                listOf(
                    ChangelogItem("Reducing Argo reconnects", "The shared watchdog tore down and rebuilt the whole Argo connection after two slow probes. Argo now keeps its own session: a keep-alive every minute, a health check every 30 s through two hosts, and only after ~90 s of real silence a fresh session on the same server. After a network drop it gets a fresh session instead of replaying an expired one.", Icons.Default.Sync),
                    ChangelogItem("Argo log with times and a copy button", "Every drop is logged with its time and cause; «Copy the whole log» to send it.", Icons.Default.ContentCopy),
                    ChangelogItem("Auto-switch only for V2Ray configs", "With auto-switch on, Argo and other methods were swapped for a V2Ray config; not any more.", Icons.Default.SwapHoriz),
                    ChangelogItem("Squeezed rows fixed", "A long value (an IPv6 address in Geph or Psiphon) left the title one letter wide. The title now always keeps its room and the value wraps to two lines.", Icons.Default.FormatAlignRight),
                )
            ),
            ChangelogVersion(
                "Version 1.5.2",
                listOf(
                    ChangelogItem("A living bottom bar", "A pool of light springs under the current section, a soft sheen crosses the glass and gold dust drifts inside it.", Icons.Default.AutoAwesome),
                    ChangelogItem("A new Home button", "A turning gold ring with an orbiting spark and a breathing halo; it spins fast and ripples while connecting, turns green with calm green rings once connected, and the rocket floats while it waits.", Icons.Default.RocketLaunch),
                    ChangelogItem("Home background", "The glows breathe, the gold swooshes sway with a light running along them, and now and then a star shoots.", Icons.Default.Star),
                    ChangelogItem("Smoother than before", "The home is no longer rebuilt on every animation frame, only redrawn: smoother motion and less battery.", Icons.Default.Speed),
                )
            ),
            ChangelogVersion(
                "Version 1.5.1",
                listOf(
                    ChangelogItem("Every app looks like Argo", "All method pages share one layout and order: connect first, then the config counts and their state, then the connection with live speed and totals, then a live chart, then settings, and the config list last.", Icons.Default.Dashboard),
                    ChangelogItem("Live upload/download chart", "Each method page shows the last minute, gliding forward every second; it does not restart between pages.", Icons.Default.ShowChart),
                    ChangelogItem("Smooth animations", "A calm living background, a connect button that ripples and pulses, springy presses on buttons and cards, and a soft entrance for every app.", Icons.Default.AutoAwesome),
                    ChangelogItem("Broken tests removed", "The seven tests that always failed are gone.", Icons.Default.Build),
                )
            ),
            ChangelogVersion(
                "Version 1.5.0",
                listOf(
                    ChangelogItem("A new look: Gold Night", "The design you picked: black, gold-rimmed glass cards and gold buttons, on every page.", Icons.Default.Palette),
                    ChangelogItem("A new home", "The gold power ring over a dotted world map, a status pill with IP, live speed and totals, four figures (ping, session, working configs, methods), the best methods on this network, Smart connect, and a bottom bar with VPNs, Tools, Configs and Settings.", Icons.Default.Home),
                    ChangelogItem("A new logo", "A gold shield with an M, on the app icon too.", Icons.Default.Shield),
                    ChangelogItem("A new intro", "Stars, gold swooshes, rings of light and a shield that draws itself, in the app's own colours.", Icons.Default.AutoAwesome),
                    ChangelogItem("Official Telegram channel", "The Telegram button at the top of the home opens the official channel (@official_mma) directly; join for announcements and updates.", Icons.Default.Campaign),
                )
            ),
            ChangelogVersion(
                "Version 1.4.9",
                listOf(
                    ChangelogItem("Every page in one look, and readable", "Text whose colour was too close to the background is now white and readable. The method pages are drawn in the home screen's Nova look.", Icons.Default.Palette),
                    ChangelogItem("Configs rebuilt, with full control", "34 GitHub lists and 27 Telegram channels. Fetch from one source only, pick which kinds are tested, how many per round and how many at once, auto-test, test again (untested, working, dead), filter by kind/state/source/country, sort, and copy, share, test or delete exactly what the filters show.", Icons.Default.Tune),
                    ChangelogItem("Argo, redesigned", "A live status orb, bridge and falcon counts, filters, a switch for every source and 7 new bridge/falcon channels. Bridges found in Configs channels reach Argo too.", Icons.Default.Hub),
                    ChangelogItem("Smart Connect on the home screen", "One tap on the Smart connect bar brings back what worked on this network; a hold opens its page.", Icons.Default.AutoAwesome),
                    ChangelogItem("A simpler About", "The developer and licence section is gone. The LAN sharing proxy's username is now «mma».", Icons.Default.Info),
                )
            ),
            ChangelogVersion(
                "Version 1.4.8",
                listOf(
                    ChangelogItem("The real reason connections failed, found and fixed", "A test on a real Android showed the Xray core never started on Android 11 and later: it looked for a free tunnel name, and Android does not let apps list the network interfaces. That one error stopped Outline, Quick Connect, V2Ray configs, NPV and every other Xray method that uses the VPN tunnel.", Icons.Default.Build),
                    ChangelogItem("New app: Configs", "Free configs for every method from 12 GitHub lists and 12 Telegram channels, each tested with a real core. Add your own source (a Telegram channel or a GitHub file link); connect, copy, add to the V2Ray list, remove the dead. Working ones feed Quick Connect and Hysteria 2 automatically.", Icons.Default.Layers),
                    ChangelogItem("Quick Connect fixed", "Its race ran every config at once in one process, so one broken config sank them all -- which is why it never connected despite low-ping servers. Now ten at a time, and a test sunk by another config is run again.", Icons.Default.Bolt),
                    ChangelogItem("Hysteria 2: a fresh list", "OpenRay's list was added (20 of 40 of its servers worked in a real test, against 6 of 40 from the old one) and is tried first.", Icons.Default.NetworkWifi),
                    ChangelogItem("Outline: working servers are no longer written off", "It used to count the previous tunnel winding down as this server failing, and rejected three working servers in a fraction of a second. Two dead lists (Epodonios, EbraSha) were also replaced with live ones.", Icons.Default.Dns),
                    ChangelogItem("Touch-only zoom", "The + and − buttons are gone: pinch to zoom, double-tap to reset. Zoom now works from on top of a planet too, and turning the sky no longer connects one.", Icons.Default.ZoomIn),
                    ChangelogItem("«Update» shows what changed", "This screen now lists the changes of the new version and of the installed one.", Icons.Default.SystemUpdate),
                )
            ),
            ChangelogVersion(
                "Version 1.4.7",
                listOf(
                    ChangelogItem("Status bar and live notification", "The connected method, exit IP, live speed and session totals on the Orbit and in the notification, with a disconnect button.", Icons.Default.Speed),
                    ChangelogItem("Full pages for Hysteria 2, Direct and Smart", "Status orb, steps, fastest servers and each method's log with a copy button.", Icons.Default.Dashboard),
                    ChangelogItem("Connection fixes", "Hysteria 2, Direct and Outline: a stale failure, measured DNS, moving on to the next server.", Icons.Default.Build),
                )
            ),
            ChangelogVersion(
                "Version 1.4.6",
                listOf(
                    ChangelogItem("Named planets", "Bigger planets with names; tap opens, hold connects.", Icons.Default.Public),
                    ChangelogItem("A new start: «Genesis»", "The intro animation was replaced.", Icons.Default.AutoAwesome),
                )
            ),
            ChangelogVersion(
                "Version 1.4.5",
                listOf(
                    ChangelogItem("Nothing to type", "No method asks for an IP or a config; methods without public servers were removed.", Icons.Default.DoneAll),
                    ChangelogItem("The Orbit home", "A new home: the methods as planets around a core.", Icons.Default.Public),
                )
            ),
            ChangelogVersion(
                "Version 1.4.4",
                listOf(
                    ChangelogItem("The «Nova» design", "New colours and parts on every screen.", Icons.Default.Palette),
                    ChangelogItem("Lantern is back", "As its own package in the «Update» store.", Icons.Default.Lightbulb),
                )
            ),
            ChangelogVersion(
                "Version 1.4.3",
                listOf(
                    ChangelogItem("The «Update» store", "Each core updates on its own, and the app by a small patch instead of a full download.", Icons.Default.SystemUpdate),
                )
            ),
            ChangelogVersion(
                "Version 1.0.0",
                listOf(
                    ChangelogItem(
                        "MMA",
                        "The first MMA build.",
                        Icons.Default.NewReleases
                    ),
                    ChangelogItem(
                        "The Gereh messenger is gone",
                        "The Telegram fork, Gereh's Rust core, its tile, widget and links are out of the app. It is lighter and no longer asks for the Telegram fork's microphone, Bluetooth and camera permissions.",
                        Icons.Default.Delete
                    ),
                    ChangelogItem(
                        "The store is gone",
                        "No engine, worker or data file is downloaded at run time from the original developer's channel or from GitHub; what is inside the APK is what runs.",
                        Icons.Default.Block
                    ),
                    ChangelogItem(
                        "In-app updates are off",
                        "Until you set your own update repository in app/build.gradle (UPDATE_REPO), the app never looks for a new version.",
                        Icons.Default.SystemUpdate
                    ),
                )
            ),
        )
    }
