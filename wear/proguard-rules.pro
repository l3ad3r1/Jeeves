# WorkManager keeps its jobs in a Room database that Room opens by reflection (the generated
# WorkDatabase_Impl's no-argument constructor). Without this R8 strips it and the watch app
# crashes at start-up in androidx.startup. Same rule as :app's proguard-rules.pro.
-keep class * extends androidx.room.RoomDatabase { <init>(); *; }
