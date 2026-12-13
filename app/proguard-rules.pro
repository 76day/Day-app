# Правила для Compose и AndroidX приходят вместе с библиотеками.

# MediaPipe (локальная модель): библиотека использует JNI и protobuf
-keep class com.google.mediapipe.** { *; }
-dontwarn com.google.mediapipe.**
-dontwarn com.google.protobuf.**
-dontwarn javax.lang.model.**
-dontwarn autovalue.shaded.**

# Tesseract (OCR): методы вызываются из нативного кода
-keep class com.googlecode.tesseract.android.** { *; }

# PDFBox-Android: читает ресурсы и использует рефлексию
-keep class com.tom_roush.pdfbox.** { *; }
-dontwarn com.tom_roush.pdfbox.**
-dontwarn com.gemalto.jp2.**
-dontwarn org.bouncycastle.**
-dontwarn org.apache.commons.logging.**
-dontwarn java.awt.**
-dontwarn javax.imageio.**
-dontwarn javax.xml.bind.**

# Tink (EncryptedSharedPreferences)
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**
-dontwarn com.google.crypto.tink.**

# PdfRenderer.Page.searchText читается рефлексией (Android 15+)
-keep class android.graphics.pdf.** { *; }
