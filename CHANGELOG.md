# Changelog

## [0.2.3](https://github.com/Cloudeko/cloudeko-artifacts/compare/v0.2.2...v0.2.3) (2026-12-28)


### Fixes

* the windows binary builds with graalvm community 25.6 ([4fd90ff](https://github.com/Cloudeko/cloudeko-artifacts/commit/4fd90ffb61c608c5de2ea1f37f7bc8336f355432))

## [0.2.2](https://github.com/Cloudeko/cloudeko-artifacts/compare/v0.2.1...v0.2.2) (2026-12-24)


### Fixes

* the native image uses the settings of cloudeko-parent ([a76c14a](https://github.com/Cloudeko/cloudeko-artifacts/commit/a76c14af80084aba688b57009e29db1d6c9f25b5))

## [0.2.1](https://github.com/Cloudeko/cloudeko-artifacts/compare/v0.2.0...v0.2.1) (2026-12-23)


### Chores

* release 0.2.1 ([33c51d9](https://github.com/Cloudeko/cloudeko-artifacts/commit/33c51d99ac6b3ad9bb0c48d55531e0b8080b577d))

## [0.2.0](https://github.com/Cloudeko/cloudeko-artifacts/compare/v0.1.1...v0.2.0) (2026-12-19)


### Features

* a download without a checksum stores the file under its own sha256 ([deb2490](https://github.com/Cloudeko/cloudeko-artifacts/commit/deb24909af82eefa7ab67d9aae9b9839e41467ea))

## [0.1.1](https://github.com/Cloudeko/cloudeko-artifacts/compare/v0.1.0...v0.1.1) (2026-12-19)


### Fixes

* a cancelled watch of downloads stops watching ([374a9c1](https://github.com/Cloudeko/cloudeko-artifacts/commit/374a9c1edf49ccf4db925a9ee002d9f0baf38416))
* a watch sends a download it names twice once, and a cancelled call never watches ([8cfe093](https://github.com/Cloudeko/cloudeko-artifacts/commit/8cfe09341727370f40f8323e9e1620fb59d9e621))
* stored files are read-only on windows too ([226a108](https://github.com/Cloudeko/cloudeko-artifacts/commit/226a108623adb50f88e3eee69f80d4ced71fc4b1))


### Dependencies

* update dependency dev.cloudeko:cloudeko-parent to v0.1.1 ([#5](https://github.com/Cloudeko/cloudeko-artifacts/issues/5)) ([61ab0e8](https://github.com/Cloudeko/cloudeko-artifacts/commit/61ab0e840d4d5dfe31295ab92ce0d6f56b5c0b13))

## 0.1.0 (2026-12-16)


### Features

* cloudeko-artifacts stores files by digest and downloads them ([6b3d5b0](https://github.com/Cloudeko/cloudeko-artifacts/commit/6b3d5b0e934901c41362c9193fb5d2f11eb0fb98))


### Fixes

* a url whose file name is not a valid path is refused ([ed21a28](https://github.com/Cloudeko/cloudeko-artifacts/commit/ed21a28eee8cde2faac9f74ca3f59bc4367ff79c))
