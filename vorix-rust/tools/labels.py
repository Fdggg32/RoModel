"""Optional. Bake Arabic labels into a single alpha atlas with Pillow + libraqm.
Install fonts-noto-core on Linux. The generated texture is committed, so CI needs no fonts.
"""
from pathlib import Path
from PIL import Image, ImageFont, ImageDraw
import itertools, struct

root = Path(__file__).resolve().parent.parent
words = """FPS|ms|مباشر|آخر قياس|اضغط للقياس|جار القياس|قياس مباشر لمدة ١٠ ثوانٍ|توقف القياس|VORIX|RUST
X|Y|Z|OBJ|+|-|.|مكعب|كرة|أسطوانة
مخروط|حلقة|سطح|هرم|كبسولة|مدار|تحريك|تدوير|تحجيم|نحت
إضافة|تم الحفظ|تعذّر الحفظ|تعذّر فتح المشروع|مشروع|المشاريع|جديد|فتح|حالي|إضافة مجسم
العناصر|الخامة|التحريك|الشبكة|لامع|مطفي|تثبيت على الأرض|حر|رفع|خفض
تركيز|تشغيل|إيقاف|تسجيل البداية|تسجيل النهاية|البداية|النهاية|مسح الحركة|سجّل وضع البداية والنهاية|تم تسجيل الوضع
تصدير المجسمات|تم التصدير إلى التنزيلات|تعذّر التصدير|يتطلب أندرويد ١٠|لا توجد مجسمات ظاهرة|وصلت إلى حد المجسمات|المساعدة|طريقة الاستخدام|اسحب في الفراغ لتدوير الكاميرا|قرّب بإصبعين أو اسحبهما لنقل المشهد
اختر أداة ثم اسحب فوق المجسم|اضغط على مجسم لتحديده|الحفظ تلقائي على هذا الجهاز|اختر مجسمًا أولًا|اضغط على مجسم أو أضف واحدًا|لقطات الحركة|إغلاق|ابدأ بمشهد فارغ|استُعيدت نسخة احتياطية|تعذّر حفظ التفضيلات
اختر مشروعًا سليمًا|أظهر المجسم أولًا|لا توجد حركة ظاهرة|لا توجد مساحة كافية|تعذّر الفتح|استُعيد العرض|التصدير جارٍ بالفعل|جارٍ تصدير المجسمات|الأداء|الأداء والطاقة
متوسط|حد الإطارات|تلقائي|توفير الطاقة|ظلال المجسمات|٣٠ إطارًا في الثانية بدون ظلال|متوسط آخر اختبار|اضغط لبدء اختبار مدته ١٠ ثوانٍ|اختبار ١٠ ثوانٍ|إيقاف الاختبار
يتحدد المعدل الفعلي حسب الشاشة والجهاز
الرسومات|محرك الرسومات|المحرك النشط|Vulkan|GLES 3|GLES 2|جودة الظلال|خفيفة|متوازنة|عالية
استوديو|غروب|باردة|الظلال|الانعكاسات|وضع التوافق|إضاءة المشهد|توفير الطاقة مفعّل|محرك بديل"""
words += """
تعديل|رؤوس|حواف|أوجه|تم|تناظر|عكس أفقي|بثق|إطار داخلي|شطف|قطع حلقي|تقسيم|تنعيم
المس رأسًا ثم اسحبه|المس حافة لتعديلها|المس وجهًا لتعديله
بلغت حد تفاصيل المجسم|تعذّر تعديل هذا الجزء|حدّد جزءًا أولًا|اختر حلقة من أوجه رباعية|لا يوجد جزء متناظر|غيّر محور التحريك"""
words += """
A|B|تحديد|متعدد|مستطيل|دمج|طرح|تقاطع|توسيط|تبديل|إلغاء التحديد|المحدد|ضبط
اختر مجسمين مغلقين|النتيجة فارغة|المجسمان لا يتداخلان|تعذّر تكوين سطح مغلق|حدّد مجسمين فقط|حدّد جزءًا واحدًا
تم الدمج|تم الطرح|تم التقاطع|اسحب لتحديد المجسمات|اسحب لتحريك التحديد|الطرح يحفر الأزرق بالذهبي|المس مجسمًا لإضافته|اسحب للتحديد"""
words += """
اختر حافة فتحة واحدة|حدّد رأسين أو أكثر|أبق وجهًا واحدًا على الأقل|دمج الرؤوس|حذف الأوجه|سد الفتحة|ضبط الأدوات
مسافة البثق|عرض الشطف|عدد الدرجات|%|طبّق الأداة بعد الإغلاق|الحساب جارٍ"""
words += """
رسم|طين|نفخ|سحب|أخدود|تسطيح|ضم|تقليص|حفر|بروز|تفريق
الحجم|القوة|النعومة|ضبط افتراضي|كبّر الفرشاة أو قسّم السطح
اسحب لتشكيل السطح|مرّر لإزالة النتوءات|مرّر لتسوية السطح"""
words += """
تناظر|قناع|حماية|ممحاة|عكس|مسح|تم مسح القناع لتغيّر الشبكة"""
words += """
ضبط|شبكة النحت|الحواف|الرؤوس|المثلثات|مفعّل|متوقف|Dyntopo|تفاصيل تحت الفرشاة|خفيف|دقيق|Voxel Remesh
يتغيّر السطح ويُعاد توزيع القناع|عدد الخلايا على أطول بُعد|إعادة بناء المجسم|تمت إعادة بناء المجسم|إعادة البناء تتطلب مجسمًا مغلقًا|جرّب دقة أخرى لإعادة البناء"""
labels=list(dict.fromkeys(words.replace("\n","|").split("|")+list("0123456789")))
fonts = [ImageFont.truetype("/usr/share/fonts/truetype/noto/NotoSans"+name+".ttf",40) for name in ("-Bold","Arabic-Regular")]
W,H=2048,2048
atlas=Image.new("L",(W,H))
draw=ImageDraw.Draw(atlas)
draw.rectangle((0,0,3,3),fill=255)
entries=[]
x,y,row=6,1,0
for word in labels:
    ar=not word.isascii()
    font=fonts[ar]
    bbox=font.getbbox(word,anchor="ls")
    w,h=bbox[2]-bbox[0]+4,bbox[3]-bbox[1]+4
    if x+w>=W: x,y,row=1,y+row+2,0
    assert w<W and y+h<H
    draw.text((x+2-bbox[0],y+2-bbox[1]),word,255,font=font,anchor="ls")
    entries.append((word,x,y,w,h,bbox[1]-2))
    row=max(row,h)
    x+=w+2
# Keep a small margin below the final label. GL uses clamped, linear
# sampling without mipmaps, so the texture can end before the next power of two.
H=(y+row+5)//4*4
atlas=atlas.crop((0,0,W,H))
data=bytearray(struct.pack("<HHH",W,H,len(entries)))
for text,x,y,w,h,top in entries:
    raw=text.encode()
    data+=struct.pack("<HHHHhB",x,y,w,h,top,len(raw))+raw
# PackBits-style rows with repeated values for empty space.
pixels=atlas.tobytes()
i=0
while i<len(pixels):
    j=i+1
    while j<min(i+128,len(pixels)) and pixels[j]==pixels[i]: j+=1
    if j-i>=3: data+=bytes((127+j-i,pixels[i]))
    else:
        j=i+1
        while j<min(i+128,len(pixels)) and not (j+2<len(pixels) and pixels[j]==pixels[j+1]==pixels[j+2]): j+=1
        data+=bytes((j-i-1,))+pixels[i:j]
    i=j
(root/"assets/labels.rle").write_bytes(data)
print(len(labels),"labels", y+row, "rows",len(data),"bytes")
