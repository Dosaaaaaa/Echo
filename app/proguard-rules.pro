# R8 configuration for the release build. Turned on in S08.
#
# Echo is sideloaded, so shrinking is not about a download size limit — it is about the APK
# being the thing an attacker who takes the phone actually gets to read. Unminified, the dex
# names every class, method and field in the app: `ArchiveKey.unwrap`, `Spool.drain`,
# `LockState.verifyPin`. None of that is a secret and none of it is load-bearing for the
# security of the app, but there is no reason to hand it over either.
#
# The rules below are only what is needed. Anything added here should say why.


# --- kotlinx.serialization -----------------------------------------------------------------
#
# The library ships its own consumer rules, and this app is the easy case for them: every
# serializer is named explicitly at the call site — `json.encodeToString(Conversation.serializer(), …)`,
# never the reflective `encodeToString(value)` form — so R8 can see every one of them from an
# ordinary reference and nothing has to be kept by pattern.
#
# What is kept here is the generated `$$serializer` members, because the compiler plugin
# generates them and the annotations that describe the shape of the JSON.
#
# The stored format is not at risk from renaming: the field names in a descriptor, and the
# `@SerialName` discriminators on `PendingOp`, are string constants written at compile time,
# and R8 does not rewrite string constants. A backup written by a release build still decodes
# in a debug one, and vice versa. There is a test for the format itself in `BackupTest`.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class **$$serializer { *; }

# The one place where a renaming really could change the stored format.
#
# `Channel` and `MsgStatus` are plain `@Serializable` enums, so the plugin builds their
# descriptor from `Enum.name` at runtime rather than from string literals — and `Enum.name` is
# the name the field had. R8 as it stands renames the field and rewrites the `<clinit>` string
# to match, which keeps `name` correct by luck rather than by contract; every message on the
# phone carries a `"status":"DELIVERED"` written by a build before this one, and a release that
# started writing `"status":"i"` would make each of those conversations unreadable on the next
# launch. Keeping the constants makes it a contract.
-keepclassmembers enum com.veil.messages.data.** { *; }


# --- Tink, by way of androidx.security:security-crypto ---------------------------------------
#
# These are compile-time-only annotations — Error Prone's, and JSR-305's — that Tink's class
# files reference and that are on nobody's runtime classpath. R8 is right to notice and there
# is nothing to fix: an absent annotation is absent at runtime whether or not R8 is involved.
#
# **This block is the last thing `androidx.security` is costing us, and it goes when the
# library does.** S08 moved the preferences into Echo's own record store; the library stays for
# one release as the reader for stores written before that migration, and `PLAN.md` carries the
# box for removing it once the migration has been seen to run on the phone.
-dontwarn com.google.errorprone.annotations.CanIgnoreReturnValue
-dontwarn com.google.errorprone.annotations.CheckReturnValue
-dontwarn com.google.errorprone.annotations.Immutable
-dontwarn com.google.errorprone.annotations.RestrictedApi
-dontwarn javax.annotation.Nullable
-dontwarn javax.annotation.concurrent.GuardedBy
