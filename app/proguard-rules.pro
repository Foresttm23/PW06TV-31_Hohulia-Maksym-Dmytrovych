# R8 для release-збірки. Бібліотеки (Retrofit, OkHttp, Room, Compose, Gson 2.10+) приносять власні consumer-правила;
# тут — лише класи застосунку, які читаються рефлексією.

# Gson заповнює поля DTO за іменами через рефлексію: після перейменування R8 поля лишились би null,
# а data-класи без конструктора за замовчуванням ламаються без збереженого Signature/атрибутів.
-keepattributes Signature, InnerClasses, EnclosingMethod, *Annotation*
-keep class com.example.mse.model.** { *; }
-keep class com.example.mse.data.remote.** { *; }
-keep class com.example.mse.data.auth.** { *; }
-keep class com.example.mse.logic.JsonCodec$* { *; }

# TypeToken<List<MediaItem>> у MediaVault — анонімний підклас, generic-тип читається з Signature.
-keep class com.google.gson.reflect.TypeToken { *; }
-keep class * extends com.google.gson.reflect.TypeToken

# Номери рядків у стек-трейсах (з mapping.txt їх можна повернути до вихідних імен), без імен файлів.
-keepattributes LineNumberTable
-renamesourcefileattribute SourceFile
