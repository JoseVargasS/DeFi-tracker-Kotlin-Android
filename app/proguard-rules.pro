# Mantener DTOs de red (Gson usa reflexión sobre nombres de campos)
-keep class com.defitracker.app.data.remote.** { *; }
-keep class com.defitracker.app.tradedesk.data.broker.** { *; }
-keep class com.defitracker.app.tradedesk.domain.model.** { *; }

# MPAndroidChart
-keep class com.github.mikephil.charting.** { *; }
-dontwarn com.github.mikephil.charting.**
