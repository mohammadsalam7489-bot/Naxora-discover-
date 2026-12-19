const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_naxora_1";
const BOB_UID = "bob_naxora_2";
const CHARLIE_UID = "charlie_naxora_3";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function pastDate(msOffset = 2000) {
  return new Date(Date.now() - msOffset);
}

function sampleTrackMap(id = "saavn_song_1", title = "Kesariya", artist = "Arijit Singh") {
  return {
    trackId: id,
    title,
    artist,
    album: "Brahmastra",
    moodName: "ROMANTIC_LOVE",
    language: "Hindi",
    durationLabel: "4:28",
    durationMillis: 268000,
    bpm: 94,
    artworkUrl: "https://example.com/art.jpg",
    previewUrl: "https://example.com/audio.mp3",
    accentHex: 4294925434,
    sourceBadge: "Full • 320kbps",
  };
}

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

test("User playlists: owner CRUD succeeds; unauth, cross-user, ghost fields & future timestamps fail", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = pastDate(5000);

  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("playlists").get());

  // Valid create (no @DocumentId "id" key inside doc body)
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("playlists").doc("pl_roadtrip").set({
      userId: ALICE_UID,
      name: "Late Night Drive",
      description: "Hindi + Punjabi chill mix",
      coverColorHex: 4280146260,
      tracks: [sampleTrackMap()],
      trackCount: 1,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Partial update of tracks & name preserves createdAt and userId
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("playlists").doc("pl_roadtrip").update({
      name: "Late Night Highway",
      tracks: [sampleTrackMap(), sampleTrackMap("saavn_song_2", "Tauba Tauba", "Karan Aujla")],
      trackCount: 2,
      updatedAt: pastDate(500),
    })
  );

  // Subcollection list scoped to owner
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("playlists").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("playlists").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("playlists").doc("pl_roadtrip").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("playlists").doc("pl_roadtrip").delete());

  // Shadow field injection / @DocumentId "id" key / immutable createdAt mutation / future timestamp must fail
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("playlists").doc("pl_bad").set({
      id: "pl_bad",
      userId: ALICE_UID,
      name: "Bad",
      coverColorHex: 12345,
      tracks: [],
      trackCount: 0,
      createdAt: created,
      updatedAt: created,
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("playlists").doc("pl_roadtrip").update({
      createdAt: pastDate(100),
      updatedAt: pastDate(50),
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("playlists").doc("pl_future").set({
      userId: ALICE_UID,
      name: "Future",
      coverColorHex: 12345,
      tracks: [],
      trackCount: 0,
      createdAt: new Date(Date.now() + 120000),
      updatedAt: new Date(Date.now() + 120000),
    })
  );
});

test("Listen events: owner append-only log works; cross-user & updates fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const ts = pastDate(2000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("listen_events").doc("evt_1").set({
      userId: ALICE_UID,
      trackId: "saavn_song_1",
      title: "Kesariya",
      artist: "Arijit Singh",
      album: "Brahmastra",
      moodName: "ROMANTIC_LOVE",
      language: "Hindi",
      bpm: 94,
      eventType: "COMPLETE",
      listenedMs: 240000,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("listen_events").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("listen_events").get());
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("listen_events").doc("evt_1").update({
      eventType: "SKIP",
      updatedAt: pastDate(500),
    })
  );
});

test("Blend profiles: invite code get works for signed-in users; unfiltered list denied; cross-user write denied", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const ts = pastDate(3000);

  await assertSucceeds(
    aliceDb.collection("blend_profiles").doc("NXALICE1").set({
      ownerId: ALICE_UID,
      shareCode: "NXALICE1",
      displayName: "Alice",
      topMoods: ["ROMANTIC_LOVE", "BOLLYWOOD"],
      topArtists: ["Arijit Singh", "Karan Aujla"],
      topTrackTitles: ["Kesariya"],
      seedTracks: [sampleTrackMap()],
      totalMinutes: 145,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Friend can look up exact Blend code
  await assertSucceeds(bobDb.collection("blend_profiles").doc("NXALICE1").get());
  await assertFails(unauthDb.collection("blend_profiles").doc("NXALICE1").get());

  // Unfiltered list must fail (Query Trust); owner-scoped list succeeds
  await assertFails(bobDb.collection("blend_profiles").get());
  await assertSucceeds(aliceDb.collection("blend_profiles").where("ownerId", "==", ALICE_UID).get());

  // Cross-user hijack fails
  await assertFails(
    bobDb.collection("blend_profiles").doc("NXALICE1").update({
      displayName: "Hijacked",
      updatedAt: pastDate(500),
    })
  );
});

test("Collaborative playlists: join & member track edits succeed; non-member edit & unfiltered list fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const ts = pastDate(4000);

  await assertSucceeds(
    aliceDb.collection("collab_playlists").doc("COL778").set({
      ownerId: ALICE_UID,
      inviteCode: "COL778",
      title: "Shaadi Squad",
      memberUids: [ALICE_UID],
      memberNames: ["Alice"],
      tracks: [sampleTrackMap()],
      joinOpen: true,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Unfiltered list fails; memberUids arrayContains succeeds
  await assertFails(bobDb.collection("collab_playlists").get());
  await assertSucceeds(aliceDb.collection("collab_playlists").where("memberUids", "array-contains", ALICE_UID).get());

  // Bob joins by invite code
  await assertSucceeds(
    bobDb.collection("collab_playlists").doc("COL778").update({
      memberUids: [ALICE_UID, BOB_UID],
      memberNames: ["Alice", "Bob"],
      updatedAt: pastDate(1000),
    })
  );

  // Bob (now member) can add tracks; Charlie (non-member) cannot edit tracks
  await assertSucceeds(
    bobDb.collection("collab_playlists").doc("COL778").update({
      tracks: [sampleTrackMap(), sampleTrackMap("saavn_song_2", "Kala Chashma", "Badshah")],
      updatedAt: pastDate(500),
    })
  );
  await assertFails(
    charlieDb.collection("collab_playlists").doc("COL778").update({
      tracks: [],
      updatedAt: pastDate(200),
    })
  );
  // Bob cannot delete or close playlist (owner only)
  await assertFails(bobDb.collection("collab_playlists").doc("COL778").delete());
});

test("Jam rooms: join, react, queue & host playback control succeed; ENDED state locks updates", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const ts = pastDate(5000);

  await assertSucceeds(
    aliceDb.collection("jam_rooms").doc("JAM991").set({
      hostId: ALICE_UID,
      hostName: "Alice",
      roomCode: "JAM991",
      status: "ACTIVE",
      participantUids: [ALICE_UID],
      participantNames: ["Alice"],
      currentTrack: sampleTrackMap(),
      playingState: true,
      positionMs: 12000,
      queueTracks: [sampleTrackMap()],
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Bob joins
  await assertSucceeds(
    bobDb.collection("jam_rooms").doc("JAM991").update({
      participantUids: [ALICE_UID, BOB_UID],
      participantNames: ["Alice", "Bob"],
      updatedAt: pastDate(2000),
    })
  );

  // Bob reacts & queues a song, but cannot hijack host playbackState
  await assertSucceeds(
    bobDb.collection("jam_rooms").doc("JAM991").update({
      lastReaction: "🔥 Fire Track!",
      lastReactionBy: "Bob",
      updatedAt: pastDate(1500),
    })
  );
  await assertSucceeds(
    bobDb.collection("jam_rooms").doc("JAM991").update({
      queueTracks: [sampleTrackMap(), sampleTrackMap("saavn_3", "Apna Bana Le", "Arijit Singh")],
      updatedAt: pastDate(1200),
    })
  );
  await assertFails(
    bobDb.collection("jam_rooms").doc("JAM991").update({
      playingState: false,
      updatedAt: pastDate(1000),
    })
  );
  await assertFails(
    charlieDb.collection("jam_rooms").doc("JAM991").update({
      lastReaction: "Hack",
      lastReactionBy: "Charlie",
      updatedAt: pastDate(900),
    })
  );

  // Host updates playback & ends room -> terminal state locks all subsequent writes
  await assertSucceeds(
    aliceDb.collection("jam_rooms").doc("JAM991").update({
      playingState: false,
      status: "ENDED",
      updatedAt: pastDate(400),
    })
  );
  await assertFails(
    bobDb.collection("jam_rooms").doc("JAM991").update({
      lastReaction: "Late",
      lastReactionBy: "Bob",
      updatedAt: pastDate(100),
    })
  );
});
