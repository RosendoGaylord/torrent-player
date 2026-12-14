# Queue development branch

Draft isolated from default branch and signed CI. Pure queue state/reducer and tests only; no UI, extractor, storage, player integration or version bump. Caller must validate canonical page/media IDs, serialize events and handle actual playback/persistence. Repeat and autoplay are proposed semantics; device integration after v148 acceptance. Test execution pending.
