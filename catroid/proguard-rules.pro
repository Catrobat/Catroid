# PreferenceManager prefixes the short tag in res/xml/preferences.xml with
# android.preference and inflates it while initializing the main menu.
-keep class android.preference.TrustListEditorPreference {
    public <init>(android.content.Context,android.util.AttributeSet);
}

# Project XML, Backpack and recent bricks are shared across releases. XStream reads
# simple names in fixed packages, Gson also persists fully qualified class names.
# Both use declared fields (including those on superclasses) and generic types.
# Transient fields keep their names too: XStream skips an element that an older version
# saved for such a field, but fails if there is no field with that name.
-keepattributes Signature,InnerClasses,EnclosingMethod,RuntimeVisibleAnnotations,AnnotationDefault
-keep @interface org.catrobat.catroid.io.XStreamFieldKeyOrder { *; }
-keep @interface com.thoughtworks.xstream.annotations.** { *; }
# Annotated models can also live outside the main model packages, for example
# SetListeningLanguageBrick stores a brickspinner.LanguageObject in XML and JSON.
-keep @org.catrobat.catroid.io.XStreamFieldKeyOrder class org.catrobat.catroid.** {
    <init>();
    !static <fields>;
}
-keep class org.catrobat.catroid.content.bricks.* implements org.catrobat.catroid.content.bricks.Brick {
    <init>();
    !static <fields>;
}
-keep class org.catrobat.catroid.content.* implements java.io.Serializable {
    <init>();
    !static <fields>;
}
-keep class org.catrobat.catroid.content.backwardcompatibility.* {
    <init>();
    !static <fields>;
}
-keep class org.catrobat.catroid.common.* implements java.io.Serializable {
    <init>();
    !static <fields>;
}
-keep class org.catrobat.catroid.formulaeditor.* implements java.io.Serializable {
    <init>();
    !static <fields>;
}
-keep class org.catrobat.catroid.userbrick.* {
    <init>();
    !static <fields>;
}
# Gson recovers key and value types from these generic superclass signatures.
-keep class org.catrobat.catroid.content.bricks.ConcurrentFormulaHashMap { <init>(); }
-keep class org.catrobat.catroid.content.bricks.UserDataHashMap { <init>(); }
-keep interface org.catrobat.catroid.content.bricks.Brick
-keep interface org.catrobat.catroid.content.bricks.Brick$FormulaField
-keep interface org.catrobat.catroid.formulaeditor.UserData
-keep interface org.catrobat.catroid.content.Setting
-keep enum org.catrobat.catroid.** { public static <fields>; }

# XStream 1.4.21 also compiles class literals as class$(String) calls.
# Preserve lookup names while still removing unused desktop implementations.
-keep,allowshrinking,allowoptimization class com.thoughtworks.xstream.**
# MapperWrapper builds its delegation table by matching getMethods() names
# against literals like "realClass". Renaming an override bypasses XML aliases.
-keep interface com.thoughtworks.xstream.mapper.Mapper { public <methods>; }
# Only keep methods on live mappers. The desktop CGLIB mapper is optional.
-keepclassmembers class * implements com.thoughtworks.xstream.mapper.Mapper { public <methods>; }
-keep interface com.thoughtworks.xstream.mapper.AnnotationConfiguration
-keep class com.thoughtworks.xstream.mapper.DynamicProxyMapper$DynamicProxy
# SerializationMembers initializes a sentinel with getDeclaredMethods()[0].
-keep class com.thoughtworks.xstream.core.util.SerializationMembers$NO_METHOD_MARKER {
    private void noMethod();
}

# Version-dependent converters and mappers need their reflective constructors.
-keep class com.thoughtworks.xstream.converters.reflection.FieldUtil15 { <init>(...); }
-keep class com.thoughtworks.xstream.converters.extended.StackTraceElementFactory15 { <init>(...); }
-keep class com.thoughtworks.xstream.mapper.AnnotationMapper { <init>(...); }
-keep class com.thoughtworks.xstream.mapper.EnumMapper { <init>(...); }
-keep class com.thoughtworks.xstream.mapper.LambdaMapper { <init>(...); }
-keep class com.thoughtworks.xstream.converters.basic.*Converter { <init>(...); }
-keep class com.thoughtworks.xstream.converters.enums.*Converter { <init>(...); }
-keep class com.thoughtworks.xstream.converters.time.*Converter { <init>(...); }
-keep class com.thoughtworks.xstream.converters.reflection.LambdaConverter { <init>(...); }
-keep class com.thoughtworks.xstream.converters.reflection.*ReflectionProvider { <init>(...); }
-keep class com.thoughtworks.xstream.converters.extended.Atomic*Converter { <init>(...); }
-keep class com.thoughtworks.xstream.converters.extended.CharsetConverter { <init>(...); }
-keep class com.thoughtworks.xstream.converters.extended.CurrencyConverter { <init>(...); }
-keep class com.thoughtworks.xstream.converters.extended.DurationConverter { <init>(...); }
-keep class com.thoughtworks.xstream.converters.extended.Optional*Converter { <init>(...); }
-keep class com.thoughtworks.xstream.converters.extended.PathConverter { <init>(...); }
-keep class com.thoughtworks.xstream.converters.extended.RegexPatternConverter { <init>(...); }
-keep class com.thoughtworks.xstream.converters.extended.StackTraceElementConverter { <init>(...); }
-keep class com.thoughtworks.xstream.converters.extended.SubjectConverter { <init>(...); }
-keep class com.thoughtworks.xstream.converters.extended.ThrowableConverter { <init>(...); }
-keep class com.thoughtworks.xstream.core.util.Base64JavaUtilCodec { <init>(...); }
-keep class com.thoughtworks.xstream.core.JVM$Test { *; }

# R8 full mode needs both ends of Gson's anonymous TypeToken subclasses
# for device variables and project preferences.
-keep,allowobfuscation class com.google.gson.reflect.TypeToken
-keep,allowobfuscation class * extends com.google.gson.reflect.TypeToken

# Moshi's KotlinJsonAdapterFactory reflects on constructor parameters and properties.
-keep class org.catrobat.catroid.retrofit.models.* { *; }
-keep interface org.catrobat.catroid.retrofit.*Service { *; }
# Retrofit reads the response type from the generic signature of each service method.
# R8 full mode removes the type arguments of classes that no keep rule matches, and
# Retrofit 2.9.0 doesn't ship these rules itself (later versions do).
-keep,allowobfuscation,allowshrinking interface retrofit2.Call
-keep,allowobfuscation,allowshrinking class retrofit2.Response
-keep,allowobfuscation,allowshrinking class kotlin.coroutines.Continuation

# Paintroid saves drawing commands with Kryo. ReflectionSerializerFactory
# constructs the selected serializers by class, including the float[] serializer.
-keepclassmembers class * extends com.esotericsoftware.kryo.Serializer {
    public <init>(...);
}
-keep class org.catrobat.paintroid.command.** {
    <init>(...);
    !static !transient <fields>;
}

# libGDX pools instantiate actions by reflection. Box2D calls World from native code.
-keepclassmembers class * extends com.badlogic.gdx.scenes.scene2d.Action { <init>(); }
-keepclassmembers class * implements com.badlogic.gdx.utils.Pool$Poolable { <init>(); }
-keepclassmembers class com.badlogic.gdx.physics.box2d.World {
    boolean contactFilter(long,long);
    void beginContact(long);
    void endContact(long);
    void preSolve(long,long);
    void postSolve(long,long);
    boolean reportFixture(long);
    float reportRayFixture(long,float,float,float,float,float);
}

# HMS network-framework-compat only uses vendor APIs on supported Huawei devices.
# NetworkUtil and EmuiUtil handle missing OEM APIs. CreateFileUtil falls back to java.io.
-dontwarn android.telephony.HwTelephonyManager
-dontwarn com.huawei.android.os.BuildEx$VERSION
-dontwarn com.huawei.android.telephony.ServiceStateEx
-dontwarn com.huawei.libcore.io.ExternalStorageFile
-dontwarn com.huawei.libcore.io.ExternalStorageFileInputStream
-dontwarn com.huawei.libcore.io.ExternalStorageFileOutputStream
-dontwarn com.huawei.libcore.io.ExternalStorageRandomAccessFile

# HMS stats selects its bundled HmsHiAnalyticsUtils when standalone HiAnalytics
# isn't installed. network-common also probes for the optional Aegis helpers.
-dontwarn com.huawei.hianalytics.process.HiAnalyticsConfig$Builder
-dontwarn com.huawei.hianalytics.process.HiAnalyticsConfig
-dontwarn com.huawei.hianalytics.process.HiAnalyticsInstance$Builder
-dontwarn com.huawei.hianalytics.process.HiAnalyticsInstance
-dontwarn com.huawei.hianalytics.process.HiAnalyticsManager
-dontwarn com.huawei.hianalytics.util.HiAnalyticTools
-dontwarn com.huawei.secure.android.common.util.SafeBase64
-dontwarn com.huawei.secure.android.common.util.SafeString

# XStream guards desktop converters with JVM.isAWTAvailable()/isSwingAvailable().
-dontwarn java.awt.Color
-dontwarn java.awt.Font
-dontwarn javax.swing.plaf.FontUIResource
# Kryo's direct-buffer cleaner is a JDK implementation detail outside the Android SDK.
-dontwarn sun.nio.ch.DirectBuffer

# play-services-analytics-impl 18.2.0 ships a stale META-INF/services entry.
# Neither the protobuf service nor this one generated provider ships in the AAR.
-dontwarn com.google.protobuf.GeneratedExtensionRegistryLoader
-dontwarn com.google.protobuf.java_com_google_android_gmscore_sdk_target_granule__proguard_group_gtm_N1281923064GeneratedExtensionRegistryLite$Loader
