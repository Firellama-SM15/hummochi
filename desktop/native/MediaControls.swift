import AppKit
import MediaPlayer

// Media keys and Control Center for OuterTune. The app (Kotlin) cannot reach these
// macOS APIs, so it runs this helper and talks to it over pipes:
//   stdin:  one JSON object per change {title, artist, artwork, duration, position, playing}
//   stdout: one command per line: play | pause | toggle | next | previous | seek <sec>
// Exits when the app closes the pipe, so it can never outlive the app.

struct State: Decodable {
    let title: String
    let artist: String
    let artwork: String?
    let duration: Double
    let position: Double
    let playing: Bool
}

setvbuf(stdout, nil, _IONBF, 0)

var artworkURL: String?
var artwork: MPMediaItemArtwork?
var latest: State?

func publish() {
    guard let s = latest else { return }
    var info: [String: Any] = [
        MPMediaItemPropertyTitle: s.title,
        MPMediaItemPropertyArtist: s.artist,
        MPMediaItemPropertyPlaybackDuration: s.duration,
        MPNowPlayingInfoPropertyElapsedPlaybackTime: s.position,
        MPNowPlayingInfoPropertyPlaybackRate: s.playing ? 1.0 : 0.0,
    ]
    if let art = artwork { info[MPMediaItemPropertyArtwork] = art }
    MPNowPlayingInfoCenter.default().nowPlayingInfo = info
    MPNowPlayingInfoCenter.default().playbackState = s.playing ? .playing : .paused
}

func fetchArtwork(_ address: String?) {
    guard address != artworkURL else { return }
    artworkURL = address
    artwork = nil
    guard let address = address, let url = URL(string: address), url.scheme == "https" else { return }
    URLSession.shared.dataTask(with: url) { data, _, _ in
        guard let data = data, let image = NSImage(data: data) else { return }
        DispatchQueue.main.async {
            guard artworkURL == address else { return }
            artwork = MPMediaItemArtwork(boundsSize: image.size) { _ in image }
            publish()
        }
    }.resume()
}

func on(_ command: MPRemoteCommand, _ name: String) {
    command.addTarget { _ in
        print(name)
        return .success
    }
}

let app = NSApplication.shared
app.setActivationPolicy(.accessory) // no Dock icon

let commands = MPRemoteCommandCenter.shared()
on(commands.playCommand, "play")
on(commands.pauseCommand, "pause")
on(commands.togglePlayPauseCommand, "toggle")
on(commands.nextTrackCommand, "next")
on(commands.previousTrackCommand, "previous")
commands.changePlaybackPositionCommand.addTarget { event in
    guard let e = event as? MPChangePlaybackPositionCommandEvent else { return .commandFailed }
    print("seek \(e.positionTime)")
    return .success
}

Thread.detachNewThread {
    while let line = readLine() {
        guard let state = try? JSONDecoder().decode(State.self, from: Data(line.utf8)) else { continue }
        DispatchQueue.main.async {
            latest = state
            fetchArtwork(state.artwork)
            publish()
            FileHandle.standardError.write("shown: \(MPNowPlayingInfoCenter.default().nowPlayingInfo?.count ?? 0) fields\n".data(using: .utf8)!)
        }
    }
    exit(0)
}

app.run()
