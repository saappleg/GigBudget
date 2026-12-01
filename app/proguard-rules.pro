# Release builds are minified and resource-shrunk with R8 (see the release block in build.gradle.kts).
# Compose, Haze, Glance and ML Kit each ship their own consumer rules, so nothing is kept here yet.
# Add a keep rule here — with the reason — if a shrunk build fails on reflection the libraries miss.
