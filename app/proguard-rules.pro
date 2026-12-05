# kotlinx.serialization: keep generated serializers of the deck model
-keepclassmembers class app.stagedeck.core.deck.** { *** Companion; }
-keepclasseswithmembers class app.stagedeck.core.deck.** { kotlinx.serialization.KSerializer serializer(...); }
