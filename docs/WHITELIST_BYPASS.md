# تحقیق: ساخت «IP مجاز داخلی» — روش‌ها، تریک‌ها و باگ‌ها

> آیا کسی به ذهنش رسیده IP مجاز داخلی بسازد یا با تریک/باگ از لیست سفید رد شود؟ این سند همه‌چیزی
> را که در تحقیق پیدا شد جمع می‌کند: روش‌های عملی، تریک‌های مستند، باگ‌های موقت، و اینکه MMA
> کدام‌ها را می‌تواند بگیرد. تاریخ تحقیق: آذر ۱۴۰۵ (نوامبر ۲۰۲۶).

## ۱. لیست سفید اصلاً چیست و چرا اینقدر محکم است

لیست سفید یک لیست **اداری/سیاسی** است، نه یک نقص نرم‌افزاری که بشود پیدا کرد و سوراخ کرد:

- **برای هر کاربر، اپراتور و منطقه فرق دارد** و مدام تغییر می‌کند ([IranWire، ۲۸ اردیبهشت ۱۴۰۵](https://iranwire.com/en/features/152542-digital-darkness-how-was-irans-internet-shut-down/)).
- در **لبه شبکه (IXP و لبه ISP)** اعمال می‌شود؛ فقط مقصدهای تأییدشده از فیلتر عمومی مستثنا هستند
  ([فکت‌نامه: اینترنت طبقاتی](https://factnameh.com/fa/fact-checks/2025-07-17-iran-internet-accecibility-privilege-level)).
- عملاً **سطح سخت‌افزاری** هم دارد: «سیم‌کارت سفید» برای نهادها و سازمان‌ها با روتینگ بین‌المللی
  باز ([r/VPN، خرداد ۱۴۰۵](https://www.reddit.com/r/VPN/comments/1tli548/irans_current_censorship_is_literally/)).

یک لیست اداری را نمی‌شود «باگ زد»؛ فقط می‌شود **به آن راه پیدا کرد** (زیرساخت خودت، یا پنجره‌های
موقتی که باز می‌شوند).

## ۲. روش‌هایی که واقعاً «IP مجاز» ساختند

### ۲.۱ پل داخلی روی زیرساخت خودت (پایدارترین راه)
یک IP داخلی که **خودت** داری و به خارج راه دارد، همان «IP مجاز» است که فروشنده‌ها می‌فروختند:

- **VPS/هاست داخلی با uplink خارجی.** در قطعی، فقط ~۰٫۰۱۷٪ از IPها (~۲۰۰۰ تا) به خارج راه داشتند
  ([net4people #630](https://github.com/net4people/bbs/issues/630)) و آپلود VPSهای ایرانی به IP
  خارجی هنوز throttle نمی‌شد ([net4people #171](https://github.com/net4people/bbs/issues/171)).
  خرید یک VPS ایرانی و روشنش به‌عنوان رله = قانونی، پایدار، و دقیقاً همان مدلی که فروشنده‌های
  گیگی داشتند.
- **CDN داخلی به‌عنوان پل.** CDNهای ایرانی (مثلاً ابرآروان) origin خارجی را می‌کشند؛ ترافیک شما
  به IP داخلیِ مجاز می‌رود و CDN خودش به خارج وصل است ([بحث Arvan در net4people #171](https://github.com/net4people/bbs/issues/171)).
- **رلهٔ آمادهٔ واسطه‌ها** (سی‌وسه‌پروکسی و شبیه آن): همان محصولِ گیگیِ۱٫۵ میلیونیِ جنگ —
  در اصل فروش همین IP مجاز + پل ([NYT، ۲۸ اسفند ۱۴۰۴](https://www.nytimes.com/2026/03/18/world/middleeast/iran-internet-shutdown.html)).

> **MMA الان همین را دارد:** حالت `relay` در `tools/sarab/sarab-server.sh` دقیقاً یک رلهٔ داخلی
> روی IP مجاز شما می‌سازد و سراب آن را به‌عنوان حامل اول امتحان می‌کند.

### ۲.۲ سیم/APN مجاز (سخت‌افزاری)
- سیم‌کارت سفید (نظامی/حکومتی/سازمانی): خارج از دسترس کاربر عادی و غیرقانونی برای فروش.
- **APN سازمانی/خصوصی:** بعضی اپراتورها برای مشترکان سازمانی مسیر باز جدا دارند. عموماً با
  قرارداد سازمانی به دست می‌آید، نه تریک نرم‌افزاری.

## ۳. تریک‌ها و باگ‌های مستندشده (و سرنوشتشان)

### ۳.۱ کشف SNI سفید برای هر CIDR
در قطعی خرداد ۱۴۰۵، یک IP از کلادفلر (`104.19.229.21`) فقط با SNI مخصوص `hcaptcha.com` باز
بود و هر SNI دیگری drop می‌شد ([zapret #2142](https://github.com/bol-van/zapret/discussions/2142)).
**تریک:** برای هر CIDR دنبال SNI سفید گشتن و آن را روی آن CIDR سوار کرد. کاربردی ولی شکننده:
به‌محض شناسایی، بسته می‌شود.

### ۳.۲ جعل SNI با TTL پایین + جعل TCP Sequence (کار کرد، بعد مرد)
در قطعی کامل، `hcaptcha.com` و IPهایش باز بودند؛ مردم دو کار کردند ([net4people #626](https://github.com/net4people/bbs/issues/626)):
- **Low-TTL fake SNI:** یک ClientHello جعلی با TTL خیلی پایین می‌فرستادند تا DPI ببیند و مسیر
  «سفید» علامت بخورد، ولی به سرور نرسد.
- **TCP bad-seq:** ClientHello را با شمارهٔ توالیِ خیلی جلوتر می‌فرستادند؛ سرور رد می‌کند، DPI
  که توالی چک نمی‌کند رد می‌کند.

حدود **۴ روز** کار کرد؛ بعد DPI یک NAT با اعتبارسنجی checksum/توالی گذاشت و هر دو کشت
(اتصال خاکستری = فقط ۶ پکت!). امروز **مرده** است.

### ۳.۳ نگاشت میزبان به IP مجاز (وقتی فقط IP فیلتر بود، نه SNI)
در پنجرهٔ خرداد ۱۴۰۵ فقط فیلتر IP بود: `api.github.com` IP باز داشت و با ویرایش hosts،
سرویس‌های گوگل را به IP مجاز `216.239.38.120` نگاشتند و کار می‌کرد
([net4people #484/#485](https://github.com/net4people/bbs/issues/484)،
[گزارش bamsoftware از قطعی](https://www.bamsoftware.com/talks/pets-2025-iran/)). فقط در پنجره‌هایی
که SNI فیلتر نمی‌شد مفید است؛ خرداد ۱۴۰۵ اثبات شد که SNI هم فیلتر بوده.

### ۳.۴ تونل WebRTC روی سرویس ویدیویی داخلی (بهترین روش نرم‌افزاری موجود)
یک کانال مخفی روی تماس ویدیویی سرویس داخلی که در لیست سفید است (در روسیه VK/یاندکس، **در ایران
بَله‌میت**): به DPI یک تماس ویدیویی عادی می‌خورد ([net4people #618](https://github.com/net4people/bbs/issues/618)).

**پیاده‌سازی کامل و باز موجود است:** [kulikov0/whitelist-bypass-iran](https://github.com/kulikov0/whitelist-bypass-iran)
- دو حالت: ویدیوی VP8 یا SCTP DataChannel؛ لایهٔ تونل و مالتی‌پلکس آماده.
- معماری‌اش با MMA یکی است: VpnService → tun2socks → SOCKS5 → هستهٔ Go؛ خروجی SOCKS5.
- اندروید، iOS، دسکتاپ و headless دارد؛ مستندات فارسی هم دارد.
- **محدودیت:** سمت «سازنده» (free internet) باید روی یک دستگاه با اینترنت آزاد (دسکتاپ/VPS)
  با حساب بَله بالا باشد؛ یعنی مدل استقرارش با بقیهٔ حامل‌های MMA فرق دارد (لینک join).

### ۳.۵ حالت‌های عبور DNS رمزنگاری‌شده (FOCI 2026)
در ایران `UDP+wait` جواب نمی‌دهد (DPI وسط مسیر پرس‌وجو را drop می‌کند)، **DoQ با هر resolverی
جواب می‌دهد**، و DoT/DoH با بعضی resolverها وقتی SNI نفرستیم ([net4people #581](https://github.com/net4people/bbs/issues/581)).
برای رفع هایجک DNS مفید است، خودِ عبور از لیست سفید نیست.

### ۳.۶ روش‌هایی که جواب ندادند
- **IPv6:** فیلتر و مسدود (zoomit؛ آزمایش در [#628](https://github.com/net4people/bbs/issues/628)).
- **TLSOS / همکاری CDN:** نیاز به همکاری خود CDN دارد ([#571](https://github.com/net4people/bbs/issues/571)) — در دسترس نیست.
- **Reality با SNI جعلی + فرگمنت سنگین:** DPI جدید ایران تا ۲۴ ساعت می‌بنددش؛ بازسازی کامل
  TCP و بازرسی فعال ([#628](https://github.com/net4people/bbs/issues/628)).
- **Tor/Snowflake/دامنه‌فرانتینگ در قطعی:** مرده ([r/VPN](https://www.reddit.com/r/VPN/comments/1tli548/irans_current_censorship_is_literally/)).

## ۴. جمع‌بندی صادقانه

1. **باگ پایداری برای «ساخت IP مجاز» وجود ندارد.** لیست سفید یک تصمیم اداری است؛ هر پنجرهٔ
   باگ‌دار (SNI سفید، badseq، فقط-IP) چند روز تا چند هفته عمر دارد و بعد با ارتقای DPI می‌بندند.
2. **پایدارترین راه، زیرساخت خودت است:** VPS داخلی یا CDN داخلی به‌عنوان پل — دقیقاً چیزی که
   فروشنده‌ها می‌فروختند و MMA با `sarab-server.sh relay` پشتیبانی می‌کند.
3. **تنها روش نرم‌افزاری کاملِ باز که الان هم کار می‌کند:** تونل WebRTC روی بَله‌میت
   (whitelist-bypass-iran). ادغام‌اش در MMA یک پروژهٔ جدی است (هستهٔ Go در CI قابل ساختن است)،
   ولی معماری‌اش با آنچه MMA الان دارد (tun2socks + SOCKS5) یکی است.
4. **اسکن SNI سفید:** Scout/CfDoctor MMA می‌تواند روی شبکهٔ فعلی دنبال پنجره‌های باز
   (SNI سفید روی CIDRها، فقط-IP) بگردد و نتیجه را به Direct/سراب بدهد — پیشنهاد اجرایی.

## منابع
- [net4people #618 — WebRTC whitelisted carriers](https://github.com/net4people/bbs/issues/618)
- [net4people #626 — low-TTL / bad-seq analysis](https://github.com/net4people/bbs/issues/626)
- [net4people #628 — DPI reassembly, Reality, CDN](https://github.com/net4people/bbs/issues/628)
- [net4people #630 — ~0.017% of IPs could reach outside](https://github.com/net4people/bbs/issues/630)
- [net4people #581 — FOCI 2026 DNS circumvention modes](https://github.com/net4people/bbs/issues/581)
- [net4people #171 — upload throttling, Arvan CDN](https://github.com/net4people/bbs/issues/171)
- [zapret #2142 — whitelisted Cloudflare SNI](https://github.com/bol-van/zapret/discussions/2142)
- [kulikov0/whitelist-bypass-iran — Bale Meet tunnel](https://github.com/kulikov0/whitelist-bypass-iran)
- [NYT — configs sold 300k–1.5M toman/GB](https://www.nytimes.com/2026/03/18/world/middleeast/iran-internet-shutdown.html)
- [IranWire — per-user/operator/region whitelist](https://iranwire.com/en/features/152542-digital-darkness-how-was-irans-internet-shut-down/)
- [فکت‌نامه — اینترنت طبقاتی و لیست سفید](https://factnameh.com/fa/fact-checks/2025-07-17-iran-internet-accecibility-privilege-level)
- [bamsoftware — PETS 2025 Iran shutdown analysis](https://www.bamsoftware.com/talks/pets-2025-iran/)
- [r/VPN — white SIMs, hardware whitelist](https://www.reddit.com/r/VPN/comments/1tli548/irans_current_censorship_is_literally/)
