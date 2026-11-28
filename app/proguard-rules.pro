# Keep default R8 optimization; reflection-free core needs minimal rules.
-keepclassmembers class * extends android.telecom.InCallService {
    public <init>();
}
