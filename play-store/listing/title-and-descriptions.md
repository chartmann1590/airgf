# Store Listing Copy

The app supports both an AI girlfriend and an AI boyfriend companion (user picks) —
naming and copy lean into the terms people actually search for ("AI girlfriend",
"AI boyfriend", "virtual companion") rather than avoiding them. Competitor apps
(Amora, Liora AI GF, Mia: AI Girlfriend) use these terms directly in titles and are
live on Play — the real policy risk is explicit sexual content, not the words
"girlfriend"/"boyfriend" themselves.

This file is the source of truth uploaded by `play-store/scripts/upload_listing.py`.
Keep it in sync if you edit copy by hand.

## App name (30 char max)
```
Amoura - AI Companion Chat
```
(26 chars)

## Short description (80 char max)
```
Friendly AI companion chat that runs privately on your phone, no account needed
```
(78 chars)

## Full description (4000 char max)

```
Amoura is your private AI girlfriend or boyfriend - a virtual companion that lives entirely on your phone. No account needed, and your chats stay on your phone. Just you and your AI companion, always available.

Whether you're looking for an AI girlfriend, an AI boyfriend, or just a caring virtual companion to talk to, Amoura adapts to you. Pick their look, personality, voice, and relationship style, and start chatting in minutes.

WHY PEOPLE LOVE AMOURA

On-Device AI - Every conversation runs locally using an on-device AI model (Gemma 4). No internet required to chat, no servers involved, nothing about your conversations leaves your phone unless you choose to report a message.

Choose Your Companion - Girlfriend, boyfriend, or partner. Pick their name, appearance, personality traits, and communication style.

3D Avatars - Multiple unique 3D characters with real-time emotional expressions, lip sync, and idle animation that make your companion feel alive.

Photo Sharing - Send a photo and your AI companion understands and reacts to it, all on your device.

Voice & Lip Sync - Multiple voice profiles with natural, word-level lip-synced speech.

Memory & Personality - Your companion remembers what matters to you and adapts their personality and communication style over time.

Proactive Messages - Your AI girlfriend or boyfriend can reach out to you first, on a schedule you control.

Safe by Design - Amoura keeps conversations friendly and non-sexual. Filters check every message both ways, every AI reply has a report button, and if you mention self-harm the app points you to crisis help. Your companion always tells you it's an AI.

Private - Conversations stay on your device and no account is required.

Amoura is a free AI companion app, supported by banner ads, with an optional subscription that removes ads.

Amoura is intended for adults (18+). Your companion is an AI, not a real person, and is not a substitute for professional help.
```

## What's new (release notes template, 500 char max)
```
Safety update: stronger content filters on every message, crisis resources, a report button on every AI reply, and fewer ads (banner only). Updated to Google Play Billing 8.
```

---

### ASO notes
- Title leads with the highest-volume search term ("AI Girlfriend"); short
  description covers "AI boyfriend" so both are indexed.
- Full description repeats "AI girlfriend" / "AI boyfriend" / "AI companion" /
  "virtual companion" naturally across different sentences - enough for
  discovery without reading as keyword-stuffed (Play's ranking system
  penalizes unnatural repetition).
- Feature bullets double as keyword coverage: "3D avatar", "on-device AI",
  "photo sharing", "voice chat" are all real search terms for this category.

### Compliance checklist for this copy
- [x] No explicit sexual terms in title/short description (ML-scanned pre-review)
- [x] Age-appropriate framing: "romantic and relationship-oriented content",
      not explicit descriptions
- [ ] Matches actual in-app content - verify feature claims (3D avatar count,
      voice profile count) still match the shipped app before publishing
- [x] Rename note included so existing docs/links to "AirGF" aren't confusing
