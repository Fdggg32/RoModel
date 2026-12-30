# VORIX Rust · Android prototype

A separate Rust editor module. It has its own Android application ID, private projects, and release artifact. The existing app and its data are independent. The only shared project configuration is module inclusion in the root settings.

## الأداء والطاقة في النسخة 0.2.0

- اضغط **الأداء** أسفل عدّاد FPS. اختر الحد التلقائي لمزامنة العرض مع الشاشة، أو سقف ٣٠ أو ٦٠ أو ٩٠ أو ١٢٠ إطارًا في الثانية. يعتمد المعدل الفعلي على الشاشة والجهاز وتعقيد المشهد.
- يطبّق **توفير الطاقة** سقف ٣٠ إطارًا ويوقف الظلال والقياس الأولي عند الفتح. أوقفه لاستعادة اختيارك السابق. يمكنك تعطيل الظلال وحدها. تُحفظ هذه الإعدادات على الجهاز لكل المشاريع.
- اضغط العدّاد أو زر **اختبار ١٠ ثوانٍ**. يعرض الشريط تقدّم الاختبار. حرّك المشهد أو شغّل الحركة للمقارنة تحت الحمل. يعرض العداد المتوسط عند النهاية وتحتفظ لوحة الأداء بآخر اختبار مكتمل في الجلسة. الضغط مرة أخرى أو تغيير إعداد الأداء أو انقطاع العرض يلغي الاختبار الجاري.
- يحسب الاختبار عدد الإطارات التي أكمل التطبيق تسليمها خلال عشر ثوانٍ، ويقسّمه على ١٠. زمن الإطار هو زمن الاختبار بالملّي ثانية مقسومًا على العدد نفسه. هذه قراءة داخل التطبيق وقد تختلف عن عدد الإطارات التي تعرضها الشاشة فعليًا. أثناء التحرير العادي يعرض العدّاد عيّنات قصيرة، وعند السكون يتوقف الرسم المستمر.
- يعمل الحفظ التلقائي في الخلفية. أثناء انشغال التخزين يبقى آخر تعديل مكتمل بانتظار الحفظ. ينتظر التطبيق اكتمال الحفظ عند تبديل المشروع أو الانتقال إلى الخلفية. يصدّر OBJ من حالة المجسمات عند الضغط، ويمكنك مواصلة التحرير أثناء التصدير.
- إذا تعذّر إنشاء نافذة الرسم أو عرض الإطار، يحاول التطبيق إعادة تهيئة الرسم بتأخير متزايد أثناء نشاط النافذة. تظل حالة المحرّر محفوظة في الذاكرة.

## حماية المشاريع في النسخة 0.1.3

- يحتفظ المحرر بآخر حالة محفوظة سابقة لكل مشروع داخل بيانات التطبيق. عند إنشاء أول حفظ أو فتح ملف قديم سليم لأول مرة، يبدأ بنسخة من الملف نفسه.
- إذا فُقد الملف أو تعذّرت قراءة محتواه، يتحقق المحرر من النسخة الاحتياطية قبل استعادتها. عند الاستعادة يحتفظ بالملف التالف باسم مستقل ويعرض رسالة. قد تسبق الحالة المستعادة آخر تعديل.
- إذا تعذّر فتح المشروع ونسخته الاحتياطية، اختر مشروعًا آخر من القائمة. لا يُكتب مشهد جديد فوق المشروع المتضرّر. إذا فشل حفظ تعديلات حالية، يظل المشروع مفتوحًا لإعادة محاولة الحفظ.
- النسخ الاحتياطية محلية وتُحذف عند مسح بيانات التطبيق أو إزالته. لا تُزِل الإصدار السابق عند التحديث.

## تجربة المحرّر

- افتح **VORIX Rust**. اختر مجسمًا باللمس واسحب في الفراغ لتدوير الكاميرا. حرّك إصبعين للتنقل أو باعد بينهما للتقريب. اضغط مؤشر الاتجاهات للعودة إلى المنظور الأول.
- اختر تحريك أو تدوير أو تحجيم ثم اسحب فوق المجسم. اسحب رأس المحور الملوّن لتقييد التعديل بذلك المحور. اختر «حر» لإلغاء القيد، أو استخدم زري الزيادة والنقصان. في وضع النحت اسحب على السطح لرفعه أو خفضه.
- افتح العناصر لإخفاء مجسم أو إظهاره، والخامة لاختيار اللون واللمعان. يضبط زر التثبيت ارتفاع المجسم ليصل أدنى رأس إلى الأرض.
- عند إخفاء المجسم، يُلغى تحديده لحمايته من التعديل أو الحذف. اضغط رمز العين لإظهاره قبل تحديده. يتذكّر التطبيق إعداد الشبكة بين الجلسات والمشاريع.
- للحركة سجّل البداية ثم أغلق اللوحة وحرّك المجسم. افتح اللوحة مجددًا وسجّل النهاية وشغّل المعاينة. أوقفها بالزر الجانبي. المعاينة تتنقل بين وضعين ولا تستبدل الوضع المحفوظ.
- افتح القائمة من أعلى اليسار للتبديل بين ثلاثة مشاريع محلية أو تصدير المجسمات الظاهرة بصيغة OBJ إلى التنزيلات على أندرويد ١٠ أو أحدث. يتضمن التصدير الشكل بعد النحت والتحويلات دون الألوان والحركة.
- الحفظ محلي وتلقائي. إزالة التطبيق تمسح المشاريع الخاصة به. هذه النسخة لا تفتح ملفات التطبيق الأصلي ولا تغيّرها.

## Scope

Eight primitives, triangle picking, orbit/pan/zoom, object transforms, simple vertex sculpting, 12 colors, two finishes, two-pose previews, three save slots, 32 undo steps, up to 40 objects per scene. GLES 2 renders the studio on demand. The optional floor shadows approximate transformed bounds and are batched into one draw. Advanced mesh editing, rigging, the full timeline, asset import and the original Filament pipeline are outside this prototype.

## Build

Install the Android SDK with platform 37, NDK 26.3.11579264, JDK 21, Gradle 9.6 and stable Rust via rustup. Set ANDROID_HOME. Run these in the repository root on Linux or macOS.

```sh
gradle :vorix-rust:testRust :vorix-rust:assembleRelease
```

The project uses the Android test signing configuration. On CI the existing workflow collects the extra VORIX-Rust.apk alongside its regular artifact. The module needs no Java, Kotlin or C++ application source. Android NativeActivity loads libvorix.so. The Rust JNI bridge only handles publication to Downloads. No network or storage permissions are requested.

## Development

From this directory, run `cargo test --locked --lib` for host tests. The optional Linux preview requires EGL and GLESv2 development libraries. With Mesa installed, run `EGL_PLATFORM=surfaceless cargo run --example preview`. It produces bottom-up 1536 × 698 RGBA frames under target. The checked-in label atlas is generated from Noto Sans and Noto Sans Arabic with `python3 tools/labels.py`. Python is unnecessary for the build.

## Comparing renderer performance

On a Linux host with Mesa EGL and GLESv2, run these commands in this directory.

```sh
EGL_PLATFORM=surfaceless LIBGL_ALWAYS_SOFTWARE=1 cargo test --locked --test renderer -- --ignored
EGL_PLATFORM=surfaceless LIBGL_ALWAYS_SOFTWARE=1 LP_NUM_THREADS=4 cargo run --locked --release --example perf
```

For a comparison with an older revision, use the same `examples/perf.rs` file and machine for both builds. Run them in alternating order. The benchmark reports median microseconds per operation over five batches. It measures picking and brush movement in a 40-sphere scene, then renders the demo, all 40 spheres in view, and 4 in view with the other 36 outside the camera. Frames rotate the camera at 1536 × 698 and wait for GL completion. Set `VORIX_DUMP=1` to save the last frame of each scene as bottom-up RGBA in `target`.

Host offscreen timing does not predict Android FPS. For phone measurements, compare the same saved scene, camera, grid and animation with the FPS badge active on each build.
