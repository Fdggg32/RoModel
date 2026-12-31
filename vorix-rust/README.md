# VORIX Rust · Android prototype

A separate Rust editor module. It has its own Android application ID, private projects, and release artifact. The existing app and its data are independent. The only shared project configuration is module inclusion in the root settings.

## التناظر والقناع في النسخة 0.5.1

- من **نحت**، اختر محورًا أو أكثر من X وY وZ. اضغط المحور مرة ثانية لإيقافه. تتبع المحاور دوران المجسّم، وتنتقل ضربة الفرشاة إلى الرؤوس المتناظرة حول مركزه المحلي. تثبت رؤوس المستوى على محورها، ويتحد تأثير المناطق المتداخلة. لا يُنشئ التناظر نصفًا مفقودًا من الشبكة.
- جرّب **X** على الكرة ثم اسحب بأداة **سحب** بجانب الحافة. استخدم **قناع** ثم **حماية** للرسم على إحدى الجهتين. يظهر القناع بالبنفسجي على المجسّم المحدّد في وضع النحت فقط. أوقف X قبل الرسم إذا أردت حماية جهة واحدة.
- عند قوة 100% تحمي المنطقة الداخلية للفرشاة الرؤوس بالكامل. تقل الحماية تدريجيًا قرب الحافة مع رفع النعومة. خفّفها باستخدام **ممحاة**. **عكس** يبدّل المحمي والمكشوف، و**مسح** يزيل القناع عن المجسّم المحدّد. يمكن التراجع عن كل سحبة أو أمر بخطوة واحدة.
- يُحفظ القناع داخل المشروع ولا يلوّن الخامة أو ملف OBJ. تحتفظ كل نسخة من المجسّم بقناع مستقل. تغيير بنية الشبكة أو تحويل مجسّم أولي إلى شبكة تحرير أو تنفيذ عملية دمج أو طرح أو تقاطع يمسح القناع عن الناتج. يعيد التراجع الشبكة وقناعها.
- تتطلب المشاريع المحفوظة بقناع الإصدار 0.5.1 أو أحدث لفتح صيغة المشروع 3. تعود صيغة الحفظ إلى 1 أو 2 عند مسح كل الأقنعة والحفظ. يقرأ الإصدار الجديد المشاريع وإعدادات الفرش القديمة.

## فرش النحت في النسخة 0.5.0

- اختر الكرة البيضاء واضغط **نحت** ثم أيقونة التركيز في أسفل اليسار. اختر فرشاة من اللوحة اليمنى والمس السطح أو اسحب عليه. اسحب في الفراغ لتدوير الكاميرا وقرّب بإصبعين. يخرج **تم** أو زر الرجوع من وضع النحت.
- **رسم** يرفع أو يخفض السطح في اتجاه واحد. **طين** يبني طبقة عريضة تتبع مستوى السطح. **تنعيم** يقرّب كل رأس من متوسط جيرانه. **نفخ** يدفع كل نقطة في اتجاهها العمودي أو يعكسه للتقليص.
- **سحب** يمسك البقعة التي بدأت عليها وينقلها مع الإصبع. **أخدود** يضمّ جانبي الخط مع حفره أو إبراز وسطه. **تسطيح** يقرّب الرؤوس من مستوى محلي مشترك. **ضم** يجمع النقاط نحو مركز الفرشاة أو يفرّقها على امتداد السطح.
- اسحب **الحجم** لضبط نصف قطر الفرشاة على الشاشة، و**القوة** لتغيير شدّة الأثر، و**النعومة** لتخفيف الأثر تدريجيًا عند الأطراف. الدائرة الخارجية تبيّن الحجم والداخلية المنقطة تبيّن المنطقة كاملة التأثير. تُحفظ القيم الثلاث لكل فرشاة على الجهاز خارج المشروع. يعيد **ضبط افتراضي** الفرشاة الحالية وحدها إلى إعداداتها الأولى.
- كل سحبة غيّرت السطح تُسترجع بخطوة تراجع واحدة. إيقاف السحب والبدء بلمستين ينقل الكاميرا. يظل أثر النحت في الملف والتصدير. لا تُضاف رؤوس أثناء النحت. إذا لم تصل الفرشاة لأي رأس على وجه كبير، كبّر الفرشاة أو استخدم **تعديل** ثم **تقسيم** قبل النحت.
- للتجربة، مرّر **أخدود** على الكرة، وخفّف حواف الخط بفرشاة **تنعيم** ثم تراجع خطوة. احفظ وافتح المشروع وتحقق من بقاء الأخدود.

## التحديد وعمليات المجسمات في النسخة 0.4.1

- من المشهد اضغط **تحديد** أسفل اليمين. يظهر إطار أزرق حول المجسم الأول A، وإطار ذهبي حول الثاني B. اضغط على أي مجسم لإضافته أو إلغاء تحديده. استخدم **العناصر** لتحديد مجسم محجوب، و**تبديل** لعكس ترتيب المجسمين.
- اسحب في الفراغ لتدوير الكاميرا، أو اختر **مستطيل** واسحب حول مراكز المجسمات الظاهرة. يحل التحديد الجديد محل السابق. اختر **تحريك** واسحب المجموعة، أو استخدم المحاور والأزرار لتغيير موضعها معًا. تحافظ المجموعة على المسافات بين أجزائها.
- اختر مجسمين مغلقين. يضع **توسيط** مركز الثاني عند مركز الأول. **دمج** يجمع حجميهما، و**طرح** يحفر الأول بالثاني، و**تقاطع** يُبقي الحجم المشترك فقط. لإحداث ثقب نافذ، مدّد المجسم الثاني على أحد المحاور حتى يمرّ عبر المجسم الأول قبل تنفيذ الطرح.
- بعد نجاح العملية يحمل الأول النتيجة وخامته الأصلية، ويُخفى الثاني. يمكنك إظهاره من **العناصر** أو التراجع لاسترجاع المجسمين. إذا كانت النتيجة فارغة أو تجاوزت حدّ التفاصيل أو تعذّر إغلاق سطحها، يحتفظ المحرّر بالأصلين. انتظر رسالة النتيجة قبل تغيير التحديد. تغيير التحديد أو المشروع يلغي تطبيق الحساب المعلّق.
- من **تعديل** اختر رؤوسًا أو حواف أو أوجه، ثم فعّل **متعدد** لإضافة أجزاء باللمس أو **مستطيل** لتحديد مراكز الأجزاء المواجهة للكاميرا. تحرّك الرؤوس المشتركة مرة واحدة. يعمل **دمج الرؤوس** على مركز الرؤوس المحددة. يمكنك حذف وجه أو عدة أوجه ثم تحديد حافة واحدة من حدود فتحة بسيطة والضغط على **سد الفتحة**.
- افتح **ضبط** قبل اختيار أداة الوجه. تتراوح مسافة البثق بين ٠٫١ ووحدتين محليتين. يتراوح عرض الشطف بين ٥٪ و٧٠٪ من المسافة نحو مركز الوجه، وعدد درجاته بين ١ و٨. يستهدف البثق والشطف وجهًا واحدًا في كل عملية.
- الحدّ الحالي ٢٠٤٨ رأسًا و٤٠٩٦ مثلثًا لكل مجسم. عند تجاوز حدود نسخة سابقة افتح المشروع بهذا الإصدار أو أحدث. احفظ تجاربك في مشروع مستقل إذا كنت ستعود لإصدار سابق.

## تعديل المجسمات في النسخة 0.4.0

- حدّد مكعبًا واضغط **تعديل** أسفل اليسار، ثم اختر **أوجه** أو **حواف** أو **رؤوس**. المس الجزء المطلوب ليتلوّن بالذهبي. يعرض العدّاد السفلي عدد الرؤوس والأوجه.
- اسحب الجزء لتحريكه، أو اختر محورًا واستخدم الزرين **+** و **−** لخطوات قدرها ٠٫١. في الوضع الحر يتحرك الوجه بالزرين في اتجاه العمود عليه. اسحب في الفراغ لتدوير الكاميرا، والمس الفراغ لإلغاء تحديد الجزء.
- اختر وجهًا ثم **بثق** لتمديده أو **إطار داخلي** لتصغيره ضمن حدوده. يشطف زر **شطف** محيط الوجه بخطوة واحدة. يبقى الوجه الجديد محددًا لتكرار العملية أو تعديل الارتفاع.
- اختر حافة واضغط **قطع حلقي** لشطر صف الأوجه الرباعية المارة بها. يتوقف القطع عند الحدود المفتوحة، ويُرفض إن وصل إلى وجه مثلث.
- يضيف **تقسيم** تفاصيل إلى الشبكة كاملة مع إبقاء مواضع الرؤوس القديمة. يفيد ذلك قبل نحت وجه كبير. يطبّق **تنعيم** خطوة Catmull-Clark على المجسم كله.
- يعكس **عكس أفقي** المجسم حول محوره المحلي X. فعّل **تناظر** لتحريك الرؤوس المطابقة على الجهة الأخرى أثناء السحب أو استخدام الخطوات. يحتاج التناظر إلى وجود الطرف المقابل مسبقًا.
- تراجع عن السحبة كاملة بزر واحد، واضغط **تم** للخروج. تُحفظ التعديلات تلقائيًا وتدخل في تصدير OBJ. لتجربة سريعة، ابثق وجهًا من مكعب جديد وتحقق من ارتفاع العدّاد من ٨ رؤوس و٦ أوجه إلى ١٢ رأسًا و١٠ أوجه، ثم تراجع وأعد العملية وافتح المشروع من جديد.
- يمكن فتح المشاريع السابقة. يبقى تنسيق الحفظ القديم حتى تُعدل الشبكة فعليًا. عند حفظ أوجه جديدة يستخدم المشروع التنسيق الثاني الذي يتطلب إصدار 0.4.0 أو أحدث لفتحه. جرّب على مشروع منفصل إن كنت تحتاج إلى فتحه بإصدار سابق.

## محرك الرسومات في النسخة 0.3.0

- اضغط **الرسومات** أسفل الأداء. يعرض السطر العلوي اسم المحرك الذي يعمل حاليًا. يبدأ الوضع التلقائي بـ OpenGL ES 3 ثم يجرّب GLES 2 عند تعذّر التشغيل. يتوفر Vulkan كخيار يدوي، ويعود التطبيق إلى المسار التلقائي إذا فشلت تهيئته. يمكن اختيار GLES 2 مباشرة لوضع التوافق.
- في المحركين المتقدمين اختر إضاءة الاستوديو أو الغروب أو الإضاءة الباردة. تظهر انعكاسات بيئة الاستوديو على الخامة اللامعة فقط. لا تعرض هذه الانعكاسات المجسمات المجاورة.
- تحدد جودة الظلال طول ضلع خريطة العمق، من ٥١٢ إلى ١٠٢٤ أو ٢٠٤٨. تتغير الظلال مع الإضاءة والتحريك والنحت. يعتمد وضع التوافق على ظل أرضي تقريبي ويعطّل الخيارات غير المدعومة.
- اختر المشهد نفسه وقارن بين المحركين بالضغط على عداد الإطارات. يؤدي تبديل المحرك أو جودة الظلال إلى إعادة تهيئة نافذة الرسم مع الاحتفاظ بالمشهد. تُحفظ اختيارات الرسومات على الجهاز خارج المشاريع.

## الأداء والطاقة

- اضغط **الأداء** أسفل عدّاد FPS. اختر الحد التلقائي لمزامنة العرض مع الشاشة، أو سقف ٣٠ أو ٦٠ أو ٩٠ أو ١٢٠ إطارًا في الثانية. يعتمد المعدل الفعلي على الشاشة والجهاز وتعقيد المشهد.
- يطبّق **توفير الطاقة** سقف ٣٠ إطارًا ويوقف الظلال والانعكاسات والقياس الأولي عند الفتح. أوقفه لاستعادة اختيارك السابق. يمكنك تعطيل الظلال وحدها. تُحفظ هذه الإعدادات على الجهاز لكل المشاريع.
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

Eight primitives, triangle picking, orbit/pan/zoom, object transforms, eight touch sculpt brushes with per-brush radius, strength and falloff, 12 colors, two finishes, two-pose previews, three save slots, 32 undo steps, up to 40 objects per scene. The on-demand GLES 3 and Vulkan backends share scene preparation and GLSL lighting. A cached directional depth map covers all visible casters, including those outside the camera. GLES 2 retains batched floor shadows. Object and component selections support taps and a screen rectangle. The Android editor runs solid union, ordered subtraction and intersection on a worker, validating the output before committing a single undo step. Operations require two consistently wound closed solids. Very small features, self-intersections, non-manifold inputs and nearly coincident surfaces can fail. Edit mode also supports face extrude/inset/chamfer, quad loop cuts, vertex merging, face removal, simple hole filling, linear and Catmull-Clark subdivision, X reflection and paired movement. Limits per edited object are 2,048 welded vertices and 4,096 triangles. The advanced renderers pack visible geometry, share identical mesh allocations across duplicates and resize their initial 2.5 MiB geometry/HUD buffer on demand. Arbitrary edge bevels, rigging, the full timeline, asset import and the original Filament pipeline are outside this build.

The sculptor samples by stroke distance. It follows the connected patch of the picked triangle and scales the radius by hit depth, using welded coordinates at shared seams. It reuses adjacency while topology stays unchanged. Grab keeps initial weights as the pointer moves. Individual steps are reduced if they would flip or collapse a triangle. The guard does not detect all self-intersections. Sculpt symmetry, masks and adaptive remeshing are outside this first sculpting release.

## Build

Install the Android SDK with platform 37, NDK 26.3.11579264, JDK 21, Gradle 9.6 and stable Rust via rustup. Set ANDROID_HOME. Run these in the repository root on Linux or macOS.

```sh
gradle :vorix-rust:testRust :vorix-rust:assembleRelease
```

The project uses the Android test signing configuration. On CI the existing workflow collects the extra VORIX-Rust.apk alongside its regular artifact. The module needs no Java, Kotlin or C++ application source. Android NativeActivity loads libvorix.so. The Rust JNI bridge only handles publication to Downloads. No network or storage permissions are requested.

## Development

From this directory, run `cargo test --locked --lib` for host tests. The optional Linux preview requires EGL and GLESv2 development libraries. With Mesa installed, run `EGL_PLATFORM=surfaceless cargo run --example preview`. It produces bottom-up 1536 × 698 RGBA frames under target. The checked-in label atlas is generated from Noto Sans and Noto Sans Arabic with `python3 tools/labels.py`. Python is unnecessary for the build.

## Testing the new renderers

Run `EGL_PLATFORM=surfaceless LIBGL_ALWAYS_SOFTWARE=1 cargo test --locked --test studio -- --ignored --test-threads=1` on Linux with headless EGL, GLES 3, the Vulkan loader and a Vulkan ICD such as lavapipe. These tests exercise both offscreen renderers. A device check is needed for Android swapchains, suspend/resume and frame rate. For a smoke test, switch the API, verify the active API, change the lighting, sculpt and undo, then background and resume the app.

When editing GLSL, run `python3 tools/shaders.py` with glslangValidator on PATH or set `GLSLANG` to its executable. Commit the resulting eight SPIR-V modules in `assets/spirv`. GLES 3 embeds the GLSL source directly.

## Comparing the GLES 2 compatibility renderer

On a Linux host with Mesa EGL and GLESv2, run these commands in this directory.

```sh
EGL_PLATFORM=surfaceless LIBGL_ALWAYS_SOFTWARE=1 cargo test --locked --test renderer -- --ignored
EGL_PLATFORM=surfaceless LIBGL_ALWAYS_SOFTWARE=1 LP_NUM_THREADS=4 cargo run --locked --release --example perf
```

For a comparison with an older revision, use the same `examples/perf.rs` file and machine for both builds. Run them in alternating order. The benchmark reports median microseconds per operation over five batches. It measures picking and brush movement in a 40-sphere scene, then renders the demo, all 40 spheres in view, and 4 in view with the other 36 outside the camera. Frames rotate the camera at 1536 × 698 and wait for GL completion. Set `VORIX_DUMP=1` to save the last frame of each scene as bottom-up RGBA in `target`.

Host offscreen timing does not predict Android FPS. For phone measurements, compare the same saved scene, camera, grid and animation with the FPS badge active on each build.
