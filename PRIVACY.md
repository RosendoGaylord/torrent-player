# Privacy policy: CineTor

Last updated 16 December 2026 · [Full v179](docs/v179/README.md) and Classic v144

CineTor (`webtor.app`) is an Android BitTorrent client fork of Torrent Player.
This policy describes the CineTor fork. Its source is at
<https://github.com/RosendoGaylord/torrent-player>.

## What the developer collects

The app does not require a CineTor account or include advertising or a developer-operated analytics service. Third-party network requests are described below; those services may keep their own logs.

## What stays on your phone

Your torrent list, settings, playback positions, downloaded files, caches
(peer addresses, DHT contacts, video previews) are stored only on your device. Android's backup
covers only the app's settings file. Uninstalling the app deletes its private
data; files you saved to a shared folder stay where you put them.

## Network connections the app makes

BitTorrent is peer-to-peer. When you add or play a torrent, or seed one:

- **Peers and trackers.** Your IP address and the torrent's info hash are shared
  with the trackers, DHT nodes and peers the app connects to, and the data you
  download and upload is exchanged with those peers. This is how BitTorrent
  works and other people in the swarm can see it.
- **Public tracker list.** Once a day the app downloads a public list of
  trackers from
  `https://raw.githubusercontent.com/ngosang/trackerslist/master/trackers_best.txt`
  (GitHub). The request does not include your torrents. Up to 24 of these
  trackers are added to public torrents. Known private torrents are excluded;
  before metadata arrives, a trackerless magnet can receive public trackers.
- **WebRTC.** To connect to browser-based peers, the app asks STUN servers run
  by Google, Twilio and Cloudflare for your public address. They see your IP
  address.
- **Seeding.** Seeding is on by default: after a download completes, its pieces
  are uploaded until a share ratio of 2.0 or 180 minutes by default. The default
  upload limit is unlimited and Wi-Fi-only is off. You can change seeding settings
  or turn seeding off. Existing saved preferences take precedence.

Peer country flags and the peer map use an offline database bundled with the
app (DB-IP Lite); no lookups are sent.

- **Catalog and artwork:** TMDB receives your configured API key or bearer token and catalog requests. TMDB image servers, Jikan and Apple iTunes receive artwork or catalog requests. These services can see your IP address and request metadata.
- **Torrent search:** Emberglow and ApiBay receive your search terms when selected. Requests reveal your IP address and search terms to the provider.
- **Online media (optional):** CineTor Full uses NewPipeExtractor to contact the selected media service, and a separate Media3 player to contact its media/CDN hosts. Search terms, video URLs, IP addresses and HTTP request metadata are visible to those services. No account login is provided. Resolved media URLs are held only in memory; they are refreshed from the source page as needed. Custom Entire App DNS is used for these HTTPS requests when configured. Online media is not BitTorrent and is not seeded.
- **Online downloads (Full)** — Checking format sizes and resuming transfers can send additional requests to media servers. CineTor keeps the source page, format choices, partial files and resume checkpoints on the device. It requests fresh media links when needed. Signed media links stay in memory. Online downloads are not shared with BitTorrent peers.
- **Updates:** GitHub receives update checks and artifact requests. An optional read-only token is sent only to the GitHub API and, if remembered, is encrypted on-device using Android Keystore. Signed APK checks are local.
- **DNS:** System DNS is the default. If you select custom DNS or DoH, the resolver receives queried hostnames. Entire App extends custom resolution to supported app HTTP requests, including TMDB and artwork, not all engine traffic or external apps. DoH encrypts DNS queries, not torrent traffic.
- **Torrent links:** Opening a remote torrent file sends a request to that host.

## Permissions

- **Internet and network state:** to download and upload torrent data and pause
  transfers on networks you exclude.
- **Notifications and foreground service:** to show transfer progress and keep
  downloads running while the app is in the background.
- **Files:** only folders you pick in Android's file picker.

## Children

The app is not directed at children.

## Your responsibility

Only download and share content you have the right to. The app includes optional search through external providers and does not host their catalog or torrent content.

## Changes and contact

Changes to this policy are published in this file with a new date. Questions:
<https://github.com/RosendoGaylord/torrent-player/issues>.
