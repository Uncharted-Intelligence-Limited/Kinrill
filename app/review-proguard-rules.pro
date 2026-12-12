# Keep the API used by the separately compiled, same-certificate Android test APK.
# R8 otherwise strips Kotlin facades used only by AndroidJUnitRunner and the device test.
-keep class androidx.tracing.Trace { *; }
-keep class com.uncharted.kinrill.data.DeviceDevnet { *; }
-keep class com.uncharted.kinrill.data.FamilyVaultApi { *; }
-keep class com.uncharted.kinrill.data.WalletFunds { *; }
-keep class kotlinx.coroutines.BuildersKt* { *; }
-keep class kotlin.* { *; }
-keep class kotlin.coroutines.** { *; }
-keep class kotlin.jvm.internal.Intrinsics { *; }
-keep class kotlin.jvm.functions.* { *; }
-keep class kotlin.collections.CollectionsKt* { *; }
-keep class kotlin.collections.MapsKt* { *; }
-keep class kotlin.text.StringsKt* { *; }
