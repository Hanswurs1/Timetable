# Kotlinx serialization генерирует сериализаторы во время компиляции.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class ru.school.timetable.**$$serializer { *; }
-keepclassmembers class ru.school.timetable.** {
    *** Companion;
}
-keepclasseswithmembers class ru.school.timetable.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Room создаёт реализации DAO через KSP.
-keep class * extends androidx.room.RoomDatabase { *; }
-dontwarn androidx.room.paging.**
