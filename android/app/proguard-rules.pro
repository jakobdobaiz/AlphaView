# ProGuard / R8 rules for AlphaView (OkHttp, Kotlin Coroutines, Sony ScalarWebAPI)
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-keepattributes Signature,InnerClasses,EnclosingMethod
-keep class de.alphaview.monitor.model.** { *; }
