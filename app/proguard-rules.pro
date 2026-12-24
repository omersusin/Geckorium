#  Geckorium — ProGuard / R8 Rules
# ============================================================

# JSON support
-keep class org.json.** { *; }

# Kotlin Coroutines
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}

# ---- Model classes ----
-keepclassmembers class com.omersusin.geckorium.model.** { *; }
-keep class com.omersusin.geckorium.model.** { *; }

# ViewBinding
-keep class com.omersusin.geckorium.databinding.** { *; }

# The Firefox Account bridge is launched by name with app_process. R8 must keep
# its class name and static main() even though no Java code calls it directly.
-keep class com.omersusin.geckorium.core.FxaKeystoreBridge { *; }

# Same for the profile probe that counts rows in a copied database.
-keep class com.omersusin.geckorium.core.probe.ProfileProbeMain { *; }

# Shizuku UserService classes are loaded by name from a different process.
-keep class com.omersusin.geckorium.root.ShellUserService { *; }
-keep class com.omersusin.geckorium.IShellService { *; }
-keep class com.omersusin.geckorium.IShellService$* { *; }
-keep class rikka.shizuku.** { *; }

# Pure-Java LevelDB/Snappy used for extension storage conversion.
-keep class org.iq80.** { *; }
-dontwarn org.iq80.**
-dontwarn com.google.common.**
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**
