# Behåll appens egna klasser oförändrade (säkrast – bibliotekens kod optimeras ändå).
-keep class se.soffan.tv.** { *; }

# OkHttp / Coil / Media3 har egna regler; dessa tystar varningar om valfria beroenden.
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn javax.annotation.**
