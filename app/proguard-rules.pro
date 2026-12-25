# Lost in the Cloud Alram - ProGuard / R8 rules

# Room entities & database constructors (accessed by generated code)
-keep class com.manvajar.lostinthecloudalram.data.*Entity { *; }
-keep class * extends androidx.room.RoomDatabase
-dontwarn androidx.room.paging.**

# ZXing embedded barcode scanner
-keep class com.journeyapps.barcodescanner.** { *; }
-keep class com.google.zxing.** { *; }
-dontwarn com.google.zxing.**

# Prevent stripping Fragment constructors referenced by FragmentManager
-keep public class * extends androidx.fragment.app.Fragment {
    public <init>();
}
