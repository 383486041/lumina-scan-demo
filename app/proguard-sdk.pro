# Glide
-keep public class * implements com.bumptech.glide.module.GlideModule
-keep class * extends com.bumptech.glide.module.AppGlideModule {
 <init>(...);
}
-keep public enum com.bumptech.glide.load.ImageHeaderParser$** {
  **[] $VALUES;
  public *;
}
-keep class com.bumptech.glide.load.data.ParcelFileDescriptorRewinder$InternalRewinder {
  *** rewind();
}

# AppCompat (AuthSDK and app activities rely on this in release)
-keep class androidx.appcompat.** { *; }
-dontwarn androidx.appcompat.**

# for DexGuard only
#-keepresourcexmlelements manifest/application/meta-data@value=GlideModule

# Bugly
-dontwarn com.tencent.bugly.**
-keep public class com.tencent.bugly.**{*;}

# AOP
-adaptclassstrings
-keepattributes InnerClasses, EnclosingMethod, Signature, *Annotation*

-keepnames @org.aspectj.lang.annotation.Aspect class * {
    public <methods>;
}

# OkHttp3
-keepattributes Signature
-keepattributes *Annotation*
-keep class okhttp3.** { *; }
-keep interface okhttp3.** { *; }
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**


# 保留我们自定义控件（继承自View）不被混淆
-keep public class * extends android.view.View{
    *** get*();
    void set*(***);
    public <init>(android.content.Context);
    public <init>(android.content.Context, android.util.AttributeSet);
    public <init>(android.content.Context, android.util.AttributeSet, int);
}
-keep class com.shuyu.gsyvideoplayer.video.** { *; }
-dontwarn com.shuyu.gsyvideoplayer.video.**
-keep class com.shuyu.gsyvideoplayer.video.base.** { *; }
-dontwarn com.shuyu.gsyvideoplayer.video.base.**
-keep class com.shuyu.gsyvideoplayer.utils.** { *; }
-dontwarn com.shuyu.gsyvideoplayer.utils.**
-keep class tv.danmaku.ijk.** { *; }
-dontwarn tv.danmaku.ijk.**

-keep class com.alibaba.sdk.android.oss.** { *; }
-dontwarn okio.**
-dontwarn org.apache.commons.codec.binary.**

# ML Kit Barcode Scanning & Text Recognition (完整规则)
# ===== 关键修复：完全禁止 R8 处理 ML Kit =====
# 问题根因：ML Kit 使用复杂的内部依赖注入，R8 会破坏初始化链

# 方案1：使用 -keep 保护所有类和成员，禁止优化、混淆和收缩
-keep,includedescriptorclasses class com.google.mlkit.** { *; }
-keep,includedescriptorclasses interface com.google.mlkit.** { *; }

# 方案2：保护静态初始化块（关键！）
-keepclassmembers class com.google.mlkit.** {
    static <fields>;
    static <methods>;
}
# 保护类初始化方法
-keepclassmembers class com.google.mlkit.** {
    void <clinit>();
}

# 方案3：禁止对 ML Kit 进行任何优化
-optimizations !code/simplification/arithmetic,!code/simplification/cast,!field/*,!class/merging/*,!code/allocation/variable

# 保护 ML Kit 的所有内部类（包括匿名类和内部静态类）
-keep class com.google.mlkit.**$* { *; }
-keepnames class com.google.mlkit.**$* { *; }

# 保护 ML Kit 内部的 zz* 混淆类（这些是 ML Kit 自己的混淆，不能被 R8 再次处理）
-keep class com.google.mlkit.**.zz* { *; }
-keepclassmembers class com.google.mlkit.**.zz* { *; }

# ML Kit / Firebase 组件发现：保留注册器类名，防止 manifest meta-data 匹配失败
-keep class com.google.firebase.components.ComponentRegistrar { *; }
-keep class com.google.firebase.components.ComponentDiscoveryService { *; }
-keep class com.google.firebase.components.ComponentDiscovery { *; }
-keep class com.google.mlkit.common.internal.CommonComponentRegistrar { *; }
-keep class com.google.mlkit.vision.common.internal.VisionCommonRegistrar { *; }
-keep class com.google.mlkit.vision.barcode.internal.BarcodeRegistrar { *; }
-keep class com.google.mlkit.vision.text.internal.TextRegistrar { *; }

# 保护所有继承自 ML Kit 的类
-keep class * extends com.google.mlkit.** { *; }
-keep class * implements com.google.mlkit.** { *; }

# ===== Google Play Services ML Kit 内部类 =====
-keep,includedescriptorclasses class com.google.android.gms.internal.mlkit_vision_barcode.** { *; }
-keep,includedescriptorclasses class com.google.android.gms.internal.mlkit_vision_text.** { *; }
-keep,includedescriptorclasses class com.google.android.gms.internal.mlkit_vision_common.** { *; }
-keep,includedescriptorclasses class com.google.android.gms.internal.mlkit_common.** { *; }

# 保护 GMS 内部类的静态初始化
-keepclassmembers class com.google.android.gms.internal.mlkit_vision_barcode.** {
    static <fields>;
    static <methods>;
}
-keepclassmembers class com.google.android.gms.internal.mlkit_vision_barcode.** {
    void <clinit>();
}

# 保护所有 GMS 相关类
-keep class com.google.android.gms.vision.** { *; }
-keep class com.google.android.gms.dynamite.** { *; }
-keep class com.google.android.gms.common.** { *; }
-keep class com.google.android.gms.tasks.** { *; }
-keep class com.google.android.gms.**.zz* { *; }

# 保护 ML Kit 使用的反射
-keepclassmembers class com.google.mlkit.** {
    *;
}
-keepclassmembers class com.google.android.gms.internal.mlkit_vision_barcode.** {
    *;
}

# 保护 KeepForSdk 注解的成员
-keepclassmembers class * {
    @com.google.mlkit.common.internal.KeepForSdk *;
}

# 保护 ML Kit 使用的构造函数
-keepclassmembers class com.google.mlkit.** {
    <init>(...);
}
-keepclassmembers class com.google.android.gms.internal.mlkit_vision_barcode.** {
    <init>(...);
}

# 禁止优化 ML Kit 相关类 - 移除 allowoptimization，完全禁止任何优化
-dontoptimize

-dontwarn com.google.mlkit.**

# ===== AndroidX Startup - ML Kit 使用它进行自动初始化 =====
-keep class androidx.startup.** { *; }
-keep class * extends androidx.startup.Initializer { *; }
-keepnames class * extends androidx.startup.Initializer { *; }

# 保护 ML Kit 的 Initializer（关键！）
-keep class com.google.mlkit.common.MlKitInitializeInternal { *; }
-keep class com.google.mlkit.common.MlKitInitializeProvider { *; }
-keep class com.google.mlkit.common.internal.MlKitInitializeProvider { *; }
-dontwarn com.google.android.gms.internal.mlkit_vision_barcode.**
-dontwarn com.google.android.gms.internal.mlkit_vision_common.**
-dontwarn com.google.android.gms.internal.mlkit_common.**

# ===== 关键：保护 ML Kit bundled 版本的 native 库加载 =====
-keepclasseswithmembernames class * {
    native <methods>;
}

# 保护 ServiceLoader 模式（ML Kit 使用）
-keepnames class * implements com.google.mlkit.common.sdkinternal.ModelResource
-keepnames class * implements com.google.mlkit.common.sdkinternal.MlKitContext$ModelDownloaderProvider

# 保护 Lazy 初始化相关类
-keep class com.google.mlkit.common.sdkinternal.Lazy { *; }
-keep class com.google.mlkit.common.sdkinternal.LazyInstanceMap { *; }
-keep class com.google.mlkit.common.sdkinternal.MlKitContext { *; }
-keep class com.google.mlkit.common.sdkinternal.MlKitContext$* { *; }

# 保护 ML Kit 的 Provider 类
-keep class * extends com.google.mlkit.common.sdkinternal.OptionalModuleUtils { *; }
-keep class com.google.mlkit.vision.barcode.BarcodeScanning { *; }
-keep class com.google.mlkit.vision.barcode.BarcodeScannerOptions { *; }
-keep class com.google.mlkit.vision.barcode.BarcodeScannerOptions$Builder { *; }

# Google Play Services
-keep class com.google.android.gms.** { *; }
-dontwarn com.google.android.gms.**

# Firebase ML (ML Kit 依赖)
-keep class com.google.firebase.ml.** { *; }
-dontwarn com.google.firebase.ml.**

# CameraX
-keep class androidx.camera.** { *; }
-keep interface androidx.camera.** { *; }
-dontwarn androidx.camera.**

# ViewBinding - 防止在混淆时出现空指针
-keep class * implements androidx.viewbinding.ViewBinding {
    public static * inflate(android.view.LayoutInflater);
    public static * inflate(android.view.LayoutInflater, android.view.ViewGroup, boolean);
    public static * bind(android.view.View);
}
-keepclassmembers class * implements androidx.viewbinding.ViewBinding {
    public <methods>;
}

# ============================================
# Retrofit & Gson
# ============================================
-keepattributes Signature, InnerClasses, EnclosingMethod
-keepattributes RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations
-keepattributes AnnotationDefault
-keepclassmembers,allowshrinking,allowobfuscation interface * {
    @retrofit2.http.* <methods>;
}
-dontwarn org.codehaus.mojo.animal_sniffer.IgnoreJRERequirement
-dontwarn javax.annotation.**
-dontwarn kotlin.Unit
-dontwarn retrofit2.KotlinExtensions
-dontwarn retrofit2.KotlinExtensions$*
-if interface * { @retrofit2.http.* <methods>; }
-keep,allowobfuscation interface <1>
-keep,allowobfuscation,allowshrinking class kotlin.coroutines.Continuation
-if interface * { @retrofit2.http.* public *** *(...); }
-keep,allowoptimization,allowshrinking,allowobfuscation class <3>
-keep class retrofit2.** { *; }
-keep class com.google.gson.** { *; }
-keepclassmembers class * {
    @com.google.gson.annotations.SerializedName <fields>;
}

# ============================================
# 项目 DTO/Model 类 - 防止 Gson 序列化失败
# ============================================
-keep class com.example.lumiscan.data.remote.dto.** { *; }
-keep class com.example.lumiscan.data.local.entity.** { *; }
-keep class com.example.lumiscan.data.model.** { *; }

# ============================================
# Room Database
# ============================================
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-dontwarn androidx.room.paging.**

# ============================================
# Kotlin Coroutines
# ============================================
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-keepclassmembers class kotlinx.coroutines.** {
    volatile <fields>;
}
-keepclassmembers class kotlin.coroutines.SafeContinuation {
    volatile <fields>;
}
-dontwarn kotlinx.coroutines.**

# ============================================
# Lottie
# ============================================
-dontwarn com.airbnb.lottie.**
-keep class com.airbnb.lottie.** { *; }

# ============================================
# SmartRefreshLayout
# ============================================
-keep class com.scwang.smart.refresh.** { *; }
-dontwarn com.scwang.smart.refresh.**

# ============================================
# XPopup
# ============================================
-keep class com.lxj.xpopup.** { *; }
-dontwarn com.lxj.xpopup.**

# ============================================
# 微信 SDK
# ============================================
-keep class com.tencent.mm.opensdk.** { *; }
-keep class com.tencent.wxop.** { *; }
-keep class com.tencent.mm.sdk.** { *; }

# ============================================
# 支付宝 SDK
# ============================================
-keep class com.alipay.android.app.IAlixPay{*;}
-keep class com.alipay.android.app.IAlixPay$Stub{*;}
-keep class com.alipay.android.app.IRemoteServiceCallback{*;}
-keep class com.alipay.android.app.IRemoteServiceCallback$Stub{*;}
-keep class com.alipay.sdk.app.PayTask{ public *;}
-keep class com.alipay.sdk.app.AuthTask{ public *;}
-keep class com.alipay.sdk.app.H5PayCallback { *; }
-keep class com.alipay.android.phone.mrpc.core.** { *; }
-keep class com.alipay.apmobilesecuritysdk.** { *; }
-keep class com.alipay.mobile.framework.service.annotation.** { *; }
-keep class com.alipay.mobilesecuritysdk.face.** { *; }
-keep class com.alipay.tscenter.biz.rpc.** { *; }
-keep class org.json.alipay.** { *; }
-keep class com.alipay.tscenter.** { *; }
-keep class com.ta.utdid2.** { *;}
-keep class com.ut.device.** { *;}
-dontwarn com.alipay.**
-dontwarn com.ta.utdid2.**
-dontwarn com.ut.device.**

# ============================================
# Google Billing
# ============================================
-keep class com.android.vending.billing.** { *; }

# ============================================
# Apache POI (Word/Excel)
# ============================================
-dontwarn org.apache.**
-dontwarn org.openxmlformats.**
-dontwarn org.etsi.**
-dontwarn org.w3.**
-dontwarn com.microsoft.**
-dontwarn com.graphbuilder.**
-keep class org.apache.poi.** { *; }
-keep class org.apache.xmlbeans.** { *; }
-keep class org.openxmlformats.** { *; }
-keep class com.microsoft.schemas.** { *; }

# ============================================
# PDF Viewer
# ============================================
-keep class com.github.barteksc.** { *; }
-keep class com.shockwave.** { *; }

# ============================================
# PhotoEditor / UCrop
# ============================================
-keep class ja.burhanrashid52.photoeditor.** { *; }
-keep class com.yalantis.ucrop.** { *; }
-dontwarn com.yalantis.ucrop.**

# ============================================
# MMKV
# ============================================
-keep class com.tencent.mmkv.** { *; }

# ============================================
# XXPermissions / TitleBar / ToastUtils / EasyHttp
# ============================================
-keep class com.hjq.** { *; }
-dontwarn com.hjq.**

# ============================================
# ImmersionBar
# ============================================
-keep class com.gyf.immersionbar.** { *; }
-dontwarn com.gyf.immersionbar.**

# ============================================
# Timber
# ============================================
-dontwarn org.jetbrains.annotations.**

# ============================================
# 枚举类保护
# ============================================
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# ============================================
# Serializable / Parcelable
# ============================================
-keepclassmembers class * implements java.io.Serializable {
    static final long serialVersionUID;
    private static final java.io.ObjectStreamField[] serialPersistentFields;
    private void writeObject(java.io.ObjectOutputStream);
    private void readObject(java.io.ObjectInputStream);
    java.lang.Object writeReplace();
    java.lang.Object readResolve();
}
-keep class * implements android.os.Parcelable {
    public static final android.os.Parcelable$Creator *;
}

# ============================================
# R8 Full Mode 兼容
# ============================================
-keepattributes LineNumberTable,SourceFile
-renamesourcefileattribute SourceFile

# ============================================
# PdfBox-Android - 生成可编辑文本层 PDF
# ============================================
-keep class com.tom_roush.pdfbox.** { *; }
-keep class com.tom_roush.fontbox.** { *; }
-keep class com.tom_roush.harmony.** { *; }
-dontwarn com.tom_roush.pdfbox.**
-dontwarn com.tom_roush.fontbox.**
-dontwarn com.tom_roush.harmony.**
-dontwarn org.bouncycastle.**
