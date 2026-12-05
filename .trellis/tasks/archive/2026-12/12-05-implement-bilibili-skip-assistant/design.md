# Design

## Boundary and data flow

The missing behavior lives where the 3.20.4 seek widget reports player progress. Adapt that specific host boundary and reuse existing preferences, segment storage, prompts, marker rendering and seek behavior. Do not change persisted preference keys or default-off behavior. Restrict version-sensitive discovery to verified class and method signatures, and fail open when they are unavailable.

The existing enable switch unexpectedly turns on the separate automatic-like preference. Preserve that preference when toggling the assistant, and let the user disable auto-like without a misleading claim that skipping requires a like. A delayed auto-like is rejected when its key no longer matches the last observed video identity; the inherited like-candidate selection and rapid navigation are not device-verified.

For the verified player widget, resolve the current controller and aid/cid through the typed 3.20.4 container and director chain. Translate aid to BV, associate the widget and controller with the current video, request the existing community API, and feed millisecond progress and duration into the existing skip decision. The hook must not seek another video after a part/video switch or after the feature is disabled; reject invalid segment data and preserve playback if identity, data, or seek fails. Existing auto/manual/marker category modes are preserved for supported `skip` segments.

The community client retains the established hash-bucket protocol. Unit/instrumented fixtures exercise valid and invalid payloads, CID filtering, category selection and failure. Real service availability is not assumed; controlled fixtures for a device test are isolated from the final production build. The available 3.20.4 board should verify hook installation, active video identity, actual player seek, disabled behavior and relevant UI where practical.

## UI and accessibility

Reuse the existing native Views and prompts. UI/UX Pro Max was searched for Android video skip interactions; the applicable recommendations are readable contrast, a clear action label and adequate touch area, avoiding color-only meaning and preserving host gestures. Generated website layout and CSS recommendations are inapplicable to these Android Views. Verify the existing prompt and markers in the actual host where exercised; do not redesign unrelated settings.

## Risks and limits

The upstream service has stopped, so live community skips cannot be accepted as verified without a working compatible service. Other host versions, vertical or inline players, points-of-interest and other non-`skip` actions are not established by the observed 3.20.4 path and must be reported accurately. Reflection targets must be matched against the exact host; a hook count is not end-to-end evidence.
