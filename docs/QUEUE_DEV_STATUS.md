# Queue development branch

Draft isolated from default branch and signed CI. Pure queue state/reducer and six JUnit test methods only; no UI, extractor, storage, player integration or version bump. Caller must validate canonical page/media IDs, serialize events and handle actual playback/persistence.

Host preflight: exact OnlineQueuePolicy.kt blob dc55cf22caee7439c7ae961d5a726aae31004615 matched local Git hash and compiled under Kotlin/JVM 1.9.0. A standalone smoke harness passed 27 assertions for ordering, autoplay, repeat, previous, shuffle, deduplication, stale callbacks, foreground gating and bounds. Android Gradle/JUnit execution remains pending. No signed build or device test for this branch.

Before integration: review precedence of explicit Play Next vs forward traversal, validate canonical media keys at adapter boundary, handle removing related items and entry-ID collision with retained forward history; add explicit selection, provider metadata, queue controller/persistence and failure handling. Rebase/reconcile onto accepted v148; new UI requires owner review. Do not merge or dispatch signing before the owner tests v148.
