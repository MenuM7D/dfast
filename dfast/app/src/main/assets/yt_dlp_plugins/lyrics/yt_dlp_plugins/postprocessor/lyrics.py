import json
import os
import re
import time
import urllib.error
import urllib.parse
import urllib.request

from yt_dlp.postprocessor.common import PostProcessor
from yt_dlp.utils import PostProcessingError

API = 'https://lrclib.net/api'
USER_AGENT = 'DFast (https://github.com/MenuM7D/dfast)'
APPLICATION_ID = 'DzQSE74gVl7mtIo7csJ2ZkJhZXvr-8v3ilv7k9SB6SM'
DURATION_TOLERANCE = 5
MAX_ATTEMPTS = 4
MAX_RETRY_DELAY = 10
RETRY_CODES = (429, 500, 502, 503, 504)
TIME_BUDGET = 25  # seconds for the whole lyrics step, so it can never hold up a download
_deadline = [0.0]
_ydl = [None]  # the running YoutubeDL, set by the postprocessor
_log = [lambda msg: None]

_LRC_STAMP = re.compile(r'\[(\d+):(\d+(?:\.\d+)?)\]')
_JUNK_BRACKETS = re.compile(
    r'\s*[\(\[][^\)\]]*(?:official|video|audio|lyric|visuali[sz]er|\bhd\b|\b4k\b|\bmv\b|remaster)[^\)\]]*[\)\]]',
    re.IGNORECASE)


def _fetch(req):
    ydl = _ydl[0]
    if ydl is not None:
        try:
            from yt_dlp.networking import Request
            res = ydl.urlopen(Request(req.full_url, headers=dict(req.header_items()), extensions={'timeout': 10}))
            return json.loads(res.read().decode('utf-8'))
        except Exception as e:
            code = getattr(e, 'status', None) or getattr(getattr(e, 'response', None), 'status', None)
            if code == 404:
                return None
            _log[0](f'yt-dlp network failed ({type(e).__name__}: {e}), trying urllib')
    with urllib.request.urlopen(req, timeout=10) as res:
        return json.loads(res.read().decode('utf-8'))


def _get_json(path, params=None):
    url = f'{API}/{path}'
    if params:
        url += '?' + urllib.parse.urlencode({k: v for k, v in params.items() if v not in (None, '')})
    req = urllib.request.Request(url, headers={'User-Agent': USER_AGENT, 'Lrclib-App-Id': APPLICATION_ID})
    for attempt in range(MAX_ATTEMPTS):
        if _deadline[0] and time.time() > _deadline[0]:
            raise TimeoutError('lyrics time budget used up')
        last = attempt == MAX_ATTEMPTS - 1
        try:
            return _fetch(req)
        except urllib.error.HTTPError as e:
            if e.code == 404:
                return None
            if e.code not in RETRY_CODES or last:
                raise
            delay = _retry_delay(e.headers.get('Retry-After'), attempt)
        except (urllib.error.URLError, TimeoutError, OSError):
            if last:
                raise
            delay = _retry_delay(None, attempt)
        time.sleep(delay)


def _retry_delay(retry_after, attempt):
    """Seconds to wait, honoring Retry-After (seconds) when lrclib sends it."""
    try:
        return min(max(float(retry_after), 0), MAX_RETRY_DELAY)
    except (TypeError, ValueError):
        return min(2 ** attempt, MAX_RETRY_DELAY)


def parse_lrc(text):
    """Returns a sorted list of (milliseconds, line)."""
    lines = []
    for raw in (text or '').splitlines():
        stamps = list(_LRC_STAMP.finditer(raw))
        if not stamps:
            continue
        content = raw[stamps[-1].end():].strip()
        for s in stamps:
            ms = int((int(s.group(1)) * 60 + float(s.group(2))) * 1000)
            lines.append((ms, content))
    lines.sort(key=lambda l: l[0])
    return lines


def format_lrc(lines, offset=0):
    out = []
    for ms, content in lines:
        ms = max(0, ms + offset)
        out.append(f'[{ms // 60000:02d}:{(ms % 60000) / 1000:05.2f}]{content}')
    return '\n'.join(out)


_ANY_BRACKETS = re.compile(r'[\(\[\{\u3010\u300c\u300e\uff08][^\)\]\}\u3011\u300d\u300f\uff09]*[\)\]\}\u3011\u300d\u300f\uff09]')
_NOISE = re.compile(
    r'\b(official|music video|video|lyrics?|lyric video|video clip|audio|visuali[sz]er|hd|4k|mv|remaster(?:ed)?|karaoke)\b'
    r'|\u0643\u0644\u0645\u0627\u062a|\u0641\u064a\u062f\u064a\u0648 \u0643\u0644\u064a\u0628|\u0627\u0644\u0645\u0648\u0633\u064a\u0642\u0649|\u0627\u0644\u0631\u0633\u0645\u064a'
    r'|#\S+', re.IGNORECASE)
_FEAT = re.compile(r'\s*[\(\[]?\s*(?:feat\.?|ft\.?|featuring)\s+[^\)\]]*[\)\]]?', re.IGNORECASE)
_SEPARATORS = (' - ', ' \u2013 ', ' \u2014 ', ' | ', ' : ', ' \u2022 ')

# ---- Matching rules -------------------------------------------------------
# These rules are duplicated in LrcLibUtil.kt (the preview path in the app).
# The two must stay identical: change both in the same commit.
# 1. Only the video title can supply a track name. The artist name and bare
#    years are never searched as titles.
# 2. The artist must agree. When the request has an artist, a record by a
#    different artist is rejected.
# 3. The title must match strongly: equal after normalisation, or similar
#    enough, or one inside the other with a long enough overlap.
# 4. Duration is a real filter: 5 seconds, or 10 seconds only when the title
#    and the artist match exactly.
# 5. No match means no lyrics. Never fall back to a different song.
DURATION_TOLERANCE_EXACT = 10
TITLE_SIMILARITY = 0.85
TITLE_CONTAINS = 0.8
ARTIST_SIMILARITY = 0.75
ARTIST_CONTAINS = 0.8

_YEAR = re.compile(r'^(?:19|20)\d{2}$')
_TASHKEEL = re.compile('[\u0610-\u061a\u064b-\u065f\u0670\u06d6-\u06ed\u0640]')
_ALEF = str.maketrans({'\u0623': '\u0627', '\u0625': '\u0627', '\u0622': '\u0627', '\u0671': '\u0627',
                       '\u0649': '\u064a', '\u0626': '\u064a', '\u0624': '\u0648', '\u0629': '\u0647'})
_ARTIST_SPLIT = re.compile(r'\s*(?:,|&|/|\bwith\b|\bfeat\.?\b|\bft\.?\b)\s*|\s+\u0648\s+', re.IGNORECASE)


def _clean(text):
    text = _FEAT.sub('', text or '')
    text = _JUNK_BRACKETS.sub('', text)
    text = re.sub(r'[\u3010\u3011\u300c\u300d\u300e\u300f]', ' ', text)
    text = _NOISE.sub(' ', text)
    text = re.sub(r'[\(\[\{]\s*[\)\]\}]', ' ', text)
    return re.sub(r'\s+', ' ', text).strip(' -\u2013\u2014|:\u2022"\'')


def _norm(text):
    """Letters and digits only: lower case, Arabic letter forms unified, tashkeel dropped."""
    text = _TASHKEEL.sub('', (text or '').lower()).translate(_ALEF)
    return ''.join(ch for ch in text if ch.isalnum())


def _ratio(a, b):
    """2 * longest common subsequence / total length. Identical to ratio() in LrcLibUtil.kt."""
    if not a or not b:
        return 0.0
    if a == b:
        return 1.0
    prev = [0] * (len(b) + 1)
    for ca in a:
        cur = [0]
        for j, cb in enumerate(b, 1):
            cur.append(prev[j - 1] + 1 if ca == cb else max(prev[j], cur[j - 1]))
        prev = cur
    return 2.0 * prev[-1] / (len(a) + len(b))


def _contains(a, b, need):
    return bool(a) and bool(b) and (a in b or b in a) and min(len(a), len(b)) / max(len(a), len(b)) >= need


def _title_matches(name, title):
    a, b = _norm(name), _norm(title)
    if not a or not b:
        return False
    return a == b or _contains(a, b, TITLE_CONTAINS) or _ratio(a, b) >= TITLE_SIMILARITY


def _artist_matches(name, artist):
    req = [p for p in _ARTIST_SPLIT.split(artist or '') if _norm(p)]
    if not req:
        return True  # no artist in the request, nothing to compare against
    rec = [p for p in _ARTIST_SPLIT.split(name or '') if _norm(p)]
    if not rec:
        return False  # a record with no artist is not a confirmed match
    for r in rec:
        rn = _norm(r)
        for q in req:
            qn = _norm(q)
            if rn == qn or _contains(rn, qn, ARTIST_CONTAINS) or _ratio(rn, qn) >= ARTIST_SIMILARITY:
                return True
    return False


def _artist_pieces(artist):
    """The artist's own names, so that none of them is ever searched as a title."""
    out = set()
    for part in [artist or ''] + _ARTIST_SPLIT.split(artist or ''):
        for sep in _SEPARATORS:
            part = part.replace(sep, '|')
        for piece in part.split('|'):
            if _norm(piece):
                out.add(_norm(piece))
    return out


def _title_artist(track):
    """The artist part of an "Artist - Track" video title, when the title has that shape."""
    base = (track or '').split('|')[0]
    parts = re.split(r'\s+[-\u2013\u2014]\s+', base)
    if len(parts) < 2:
        return ''
    head = _clean(parts[0])
    if not head or _YEAR.match(head) or len(_norm(head)) < 2:
        return ''
    return head


def _resolve_artist(track, artist):
    """The artist to compare against: the title's own artist when it has one, else the channel.

    A label channel ("Free Music Nasr Mahrous") is the normal case for Arabic music, so the
    artist in the title is the better name; the channel is still accepted as a fallback.
    """
    return _title_artist(track) or (artist or '').strip()


def _artist_ok(record_artist, resolved, channel, record_track, title):
    """The record's artist must agree with the title's artist or with the channel.

    When the title names no artist and the channel is a label, the only thing left to carry
    the match is an exactly equal title, never a merely similar one.
    """
    if _artist_matches(record_artist, resolved):
        return True
    if channel and channel != resolved and _artist_matches(record_artist, channel):
        return True
    # Only a title that names no artist of its own may lean on an exact title match, and only
    # on a channel: a record by a different artist is never accepted.
    if _title_artist(title) or not channel:
        return False
    # the fallback never carries a bare year, and never a title that is only similar
    return bool(_norm(title)) and not _YEAR.match(title or '') and _norm(record_track) == _norm(title)


def _variants(track, artist, also=None, allow_no_artist=False):
    """Candidate (track, artist) pairs, most specific first, built from the video title only."""
    out = []
    art = (artist or '').strip()
    owned = _artist_pieces(art) | _artist_pieces(also or '')

    def add(title, by):
        title = _clean(title)
        by = (by or '').strip()
        if not title or len(_norm(title)) < 2:
            return
        if _norm(title) in owned or _YEAR.match(title):
            return
        if not by and art and not allow_no_artist:
            return
        if (title, by) not in out:
            out.append((title, by))

    base = track or ''
    no_brackets = _ANY_BRACKETS.sub(' ', base)
    add(base, art)
    add(no_brackets, art)
    if allow_no_artist:
        add(base, '')
        add(no_brackets, '')
    for source in (base, no_brackets):
        for sep in _SEPARATORS:
            if sep in source:
                left, right = source.split(sep, 1)
                add(right, left)
                add(left, right)
                add(right, art)
                add(left, art)
                break
    for source in (no_brackets, base):
        for piece in re.split(r'\s*[|\u2013\u2014]\s*|\s+-\s+', source):
            add(piece, art)
    return out


def _plausible(r, title, artist, duration, channel=None):
    """True only for the same song: strong title, agreeing artist, real duration."""
    if r.get('instrumental') or not (r.get('syncedLyrics') or r.get('plainLyrics')):
        return False
    name = r.get('trackName') or ''
    low = name.lower()
    for bad in ('inst', 'karaoke', 'instrumental'):
        if bad in low and bad not in (title or '').lower():
            return False
    if not _title_matches(name, title):
        return False
    if not _artist_ok(r.get('artistName'), artist, channel, name, title):
        return False
    if duration:
        diff = abs((r.get('duration') or 0) - duration)
        if diff > DURATION_TOLERANCE:
            exact = _norm(name) == _norm(title) and _norm(r.get('artistName')) == _norm(artist)
            if not (exact and diff <= DURATION_TOLERANCE_EXACT):
                return False
    return True


def _best(results, title, artist, duration, channel=None):
    best = None
    for r in results or []:
        if not _plausible(r, title, artist, duration, channel):
            continue
        diff = abs((r.get('duration') or 0) - duration) if duration else 0
        key = (0 if r.get('syncedLyrics') else 1, diff)
        if best is None or key < best[0]:
            best = (key, r)
    return best[1] if best else None


def find_lyrics(track, artist, album, duration, lrclib_id=None):
    if lrclib_id:
        return _get_json(f'get/{lrclib_id}')

    resolved = _resolve_artist(track, artist)
    # a title that names no artist leaves only a channel guess, so a title-only search may run;
    # _artist_ok then accepts it only when the title is exactly equal
    variants = _variants(track, resolved, artist, allow_no_artist=not _title_artist(track))
    # exact signature lookup first (cheap and precise)
    for t, a in variants[:3]:
        if not a:
            continue  # the exact lookup needs an artist
        res = _get_json('get', {'track_name': t, 'artist_name': a,
                                'album_name': album, 'duration': duration or None})
        if res and _plausible(res, t, a, duration, artist):
            return res
    # then searches, still requiring the same song
    for t, a in variants:
        params_list = [{'track_name': t, 'artist_name': a}] if a else [{'track_name': t}]
        params_list.append({'q': f'{a} {t}'.strip()})
        for params in params_list:
            res = _best(_get_json('search', params), t, a, duration, artist)
            if res:
                return res
    return None


def embed(path, text, synced):
    ext = os.path.splitext(path)[1].lower().lstrip('.')

    if ext == 'mp3':
        from mutagen.id3 import ID3, ID3NoHeaderError, SYLT, USLT
        try:
            tags = ID3(path)
        except ID3NoHeaderError:
            tags = ID3()
        tags.delall('USLT')
        tags.delall('SYLT')
        tags.add(USLT(encoding=3, lang='eng', desc='', text=text))
        if synced:
            tags.add(SYLT(encoding=3, lang='eng', format=2, type=1, desc='',
                          text=[(content, ms) for ms, content in synced]))
        tags.save(path)
    elif ext in ('m4a', 'mp4'):
        from mutagen.mp4 import MP4
        audio = MP4(path)
        if audio.tags is None:
            audio.add_tags()
        audio.tags['\xa9lyr'] = [text]
        audio.save()
    elif ext in ('opus', 'ogg', 'oga', 'flac'):
        import mutagen
        audio = mutagen.File(path)
        if audio is None:
            raise ValueError('unsupported file')
        audio['lyrics'] = [text]
        audio.save()
    else:
        raise ValueError(f'embedding lyrics is not supported for .{ext} files')


class LyricsPP(PostProcessor):
    """Fetches lyrics from lrclib.net and embeds them into the audio file.

    Raises PostProcessingError when the lyrics can't be fetched or aren't found,
    which fails the download.

    Must run with when=after_move: post_process plugins run before audio
    extraction, so the file would still be the original webm/m4a stream.

    Args (all optional):
      id       lrclib track id, skips matching when set
      offset   milliseconds added to every synced timestamp
      embed    1/0 write the lyrics into the file tags
      lrc      1/0 save a .lrc file next to the audio file when synced lyrics exist
    """

    def __init__(self, downloader=None, id=None, offset=0, embed=1, lrc=0, **kwargs):
        super().__init__(downloader)
        self._id = int(id) if id and str(id).isdigit() else None
        self._offset = int(offset or 0)
        self._embed = str(embed) != '0'
        self._lrc = str(lrc) == '1'

    @staticmethod
    def _artist(info):
        artist = info.get('artist') or ''
        if not artist and info.get('artists'):
            artist = info['artists'][0]
        artist = artist or info.get('uploader') or info.get('channel') or ''
        artist = re.sub(r'\s*-\s*Topic$', '', artist)
        return artist.split(',')[0].strip()

    def run(self, info):
        path = info.get('filepath')
        if not path or not os.path.exists(path):
            self.to_screen(f'Lyrics: skipped, audio file not found ({path})')
            return [], info
        _ydl[0] = self._downloader
        _log[0] = lambda msg: self.to_screen(f'Lyrics: {msg}')

        track = info.get('track') or info.get('title') or ''
        _deadline[0] = time.time() + TIME_BUDGET
        self.to_screen(f'Lyrics: searching for "{track}" by "{self._artist(info)}" ({int(info.get("duration") or 0)}s)')
        try:
            result = find_lyrics(track, self._artist(info), info.get('album') or '',
                                 int(info.get('duration') or 0), self._id)
        except Exception as e:
            # lyrics are optional: never fail a finished download because of them
            self.to_screen(f'Lyrics: lookup failed ({type(e).__name__}: {e})')
            result = None

        if not result or result.get('instrumental'):
            self.to_screen('Lyrics: no match found')
            return [], info

        synced = parse_lrc(result.get('syncedLyrics'))
        shifted = [(max(0, ms + self._offset), c) for ms, c in synced]
        plain = result.get('plainLyrics') or '\n'.join(c for _, c in synced)
        # Only mp3 has a real synced tag (SYLT). Everywhere else players expect
        # LRC text, with timestamps, inside the regular lyrics tag.
        text = format_lrc(synced, self._offset) if synced else plain

        if self._embed:
            try:
                embed(path, text, shifted)
                self.to_screen('Embedded lyrics' + (' (synced, LRC)' if shifted else ' (plain)'))
            except Exception as e:
                self.report_warning(f'Could not embed lyrics: {e}')

        if self._lrc and not shifted:
            self.to_screen('Lyrics: found, but only unsynced text exists (no .lrc written)')
        if self._lrc and shifted:
            lrc_path = os.path.splitext(path)[0] + '.lrc'
            try:
                with open(lrc_path, 'w', encoding='utf-8') as f:
                    f.write(format_lrc(synced, self._offset))
                self.to_screen(f'Lyrics: saved {os.path.basename(lrc_path)}')
            except OSError as e:
                self.to_screen(f'Lyrics: could not save .lrc ({e})')

        return [], info
