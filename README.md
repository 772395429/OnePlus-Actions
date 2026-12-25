# DroidBridge Root local diagnostics (isolated build branch)

This branch contains only the user-approved local diagnostics overlay for DroidBridge (Apache-2.0), not the OnePlus kernel project. No main/default branch files are modified. Upstream source is checked out from zephyr7030/DroidBridge at 1240abb5b1abe58a1f329440fd0b32b635c76908.

The separate LSPosed launcher exposes a UI button only for com.openai.chatgpt. The debug Root module exposes an independent foreground-confirmed diagnostic activity with two fixed read-only reports; the ChatGPT process never receives Root, credentials, tokens, or automatic results. The original DroidBridge backend's other functionality is unchanged. Do not turn on remote access for these diagnostics.

GitHub Actions builds and validates the debug Root ZIP. Install only after the build succeeds and inspect the output; disable an existing DroidBridge backend before installing the debug module. Android 17 device compatibility beyond the launcher remains untested.
