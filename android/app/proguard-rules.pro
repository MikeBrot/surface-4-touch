-dontwarn org.bouncycastle.**
-dontwarn com.jcraft.jsch.**
-dontwarn com.jcraft.jzlib.**
-dontwarn javax.naming.**
-dontwarn org.ietf.jgss.**
-dontwarn java.awt.**
-dontwarn java.beans.**

# JSch & BouncyCastle instantiate crypto algorithms dynamically via reflection
-keep class com.jcraft.jsch.** { *; }
-keep class org.bouncycastle.jce.provider.** { *; }
-keep class org.bouncycastle.jcajce.provider.** { *; }
-keep class org.bouncycastle.crypto.** { *; }
-keep class de.mikebrot.surface4touch.model.** { *; }
