"""Prepare a native Android build without npm, JavaScript or WebView."""
import hashlib
import io
from pathlib import Path
import runpy
import sys
import urllib.request
import zipfile

root = Path(__file__).resolve().parent
runpy.run_path(str(root / 'prepare-servers.py'))
folder = root / 'native/vendor'
url = 'https://codeload.github.com/termux/termux-app/zip/refs/tags/v0.118.3'
if len(sys.argv) > 1:
    archive = Path(sys.argv[1]).read_bytes()
else:
    with urllib.request.urlopen(url, timeout=90) as response:
        archive = response.read(32 * 1024 * 1024)
if hashlib.sha256(archive).hexdigest() != 'debd53a911c30f578c5b3600e5609a22b576491b20ce632e155457596ee1d291':
    raise SystemExit('Unexpected Termux source archive checksum')
with zipfile.ZipFile(io.BytesIO(archive)) as z:
    prefix = 'termux-app-0.118.3/'
    for path in z.namelist():
        if not path.endswith('.java'):
            continue
        if path.startswith(prefix+'terminal-emulator/src/main/java/com/termux/terminal/'):
            # SSH supplies the PTY. Exclude local process management, JNI,
            # reflection, queues and the upstream Android log sink.
            if Path(path).stem not in {'TerminalBuffer', 'TerminalColorScheme', 'TerminalColors',
                                       'TerminalEmulator', 'TerminalOutput', 'TerminalRow',
                                       'TextStyle', 'KeyHandler', 'WcWidth'}:
                continue
            dest = 'terminal'
        elif path == prefix+'terminal-view/src/main/java/com/termux/view/TerminalRenderer.java':
            dest = 'view'
        else:
            continue
        out = folder / 'vt/com/termux' / dest / Path(path).name
        out.parent.mkdir(exist_ok=True, parents=True)
        data = z.read(path)
        if out.name == 'TerminalEmulator.java':
            data = data.replace(b'String.format("SGR unknown', b'String.format(Locale.ROOT, "SGR unknown')
            # Any-event tracking (1003) also accepts wheel reports. We never send pointer motion.
            data = data.replace(b'case 1002:\n                return DECSET_BIT_MOUSE_TRACKING_BUTTON_EVENT;',
                                b'case 1003:\n            case 1002:\n                return DECSET_BIT_MOUSE_TRACKING_BUTTON_EVENT;')
            data = data.replace(b'String.format("\\033[<%d;', b'String.format(Locale.ROOT, "\\033[<%d;')
        if out.name == 'TerminalBuffer.java':
            # A selection owns a stable row table. Live output only clones a row
            # the first time it changes, including style-only and soft-wrap edits.
            data = data.replace(b'public TerminalBuffer(int columns, int totalRows, int screenRows) {', b"""
    private TerminalBuffer(TerminalBuffer live) {
        mColumns = live.mColumns;
        mTotalRows = live.mTotalRows;
        mScreenRows = live.mScreenRows;
        mScreenFirstRow = live.mScreenFirstRow;
        mActiveTranscriptRows = live.mActiveTranscriptRows;
        mLines = live.mLines.clone();
        for (TerminalRow row : mLines) if (row != null) row.shared = true;
    }
    public TerminalBuffer snapshot() { return new TerminalBuffer(this); }
    private TerminalRow writable(int index) {
        TerminalRow row = allocateFullLineIfNecessary(index);
        if (row.shared) mLines[index] = row = new TerminalRow(row);
        return row;
    }
    public TerminalBuffer(int columns, int totalRows, int screenRows) {""")
            for original, replacement in [
                (b'mLines[externalToInternalRow(row)].mLineWrap =', b'writable(externalToInternalRow(row)).mLineWrap ='),
                (b'mLines[blankRow].clear(style)', b'writable(blankRow).clear(style)'),
                (b'allocateFullLineIfNecessary(externalToInternalRow(dy + y2)).copyInterval', b'writable(externalToInternalRow(dy + y2)).copyInterval'),
                (b'allocateFullLineIfNecessary(row).setChar', b'writable(row).setChar'),
                (b'TerminalRow line = mLines[externalToInternalRow(y)];', b'TerminalRow line = writable(externalToInternalRow(y));'),
            ]:
                if original not in data:
                    raise SystemExit('Unexpected terminal mutation site: ' + original.decode())
                data = data.replace(original, replacement)
        if out.name == 'TerminalRow.java':
            data = data.replace(b'final long[] mStyle;', b"""final long[] mStyle;
    boolean shared;
    TerminalRow(TerminalRow row) {
        mColumns = row.mColumns;
        mText = row.mText.clone();
        mSpaceUsed = row.mSpaceUsed;
        mStyle = row.mStyle.clone();
        mLineWrap = row.mLineWrap;
        mHasNonOneWidthOrSurrogateChars = row.mHasNonOneWidthOrSurrogateChars;
    }""")
        if out.name == 'TerminalRenderer.java':
            # A translated history viewport needs the next row at the lower edge.
            data = data.replace(b'int selectionX2) {', b'int selectionX2, boolean partialRow) {')
            data = data.replace(b'final int endRow = topRow + mEmulator.mRows;',
                                b'final int endRow = topRow + mEmulator.mRows + (partialRow && topRow < 0 ? 1 : 0);')
            data = data.replace(b'int selectionX2, boolean partialRow) {', b"""int selectionX2, boolean partialRow) {
        render(mEmulator, canvas, topRow, selectionY1, selectionY2, selectionX1, selectionX2, partialRow, null);
    }
    public final void render(TerminalEmulator mEmulator, Canvas canvas, int topRow,
            int selectionY1, int selectionY2, int selectionX1, int selectionX2, boolean partialRow, TerminalBuffer snapshot) {""")
            data = data.replace(b'final TerminalBuffer screen = mEmulator.getScreen();',
                                b'final TerminalBuffer screen = snapshot == null ? mEmulator.getScreen() : snapshot;')
            data = data.replace(b'final boolean cursorVisible = ', b'final boolean cursorVisible = snapshot == null && ')
            # Keep the terminal grid intact, including cursor and background cells.
            # Apply any glyph fitting only to the text after the rectangles are drawn.
            start = data.index(b'        mes = mes / mFontWidth;')
            end = data.index(b'        if (backColor != palette', start)
            data = data[:start] + b'        boolean savedMatrix = false;\n' + data[end:]
            data = data.replace(b'// The text alignment is the default Paint.Align.LEFT.', b"""// Center narrow fallback glyphs, and shrink oversized ones proportionally.
            float cellWidth = runWidthColumns * mFontWidth;
            if (mes > 0 && Math.abs(mes - cellWidth) > mFontWidth * 0.01f) {
                boolean tile = text[startCharIndex] >= 0x2500 && text[startCharIndex] <= 0x259f;
                if (mes < cellWidth && !tile) {
                    left += (cellWidth - mes) / 2f;
                } else {
                    float scale = cellWidth / mes;
                    canvas.save();
                    // Box drawing and block elements must still meet at cell boundaries.
                    canvas.scale(scale, tile ? 1f : scale, left, y - mFontLineSpacing / 2f);
                    savedMatrix = true;
                }
            }""")
            data = data.replace(b'draw this code point scaled to match what wcwidth() expects.',
                                b'draw this code point separately in its assigned cells.')
        out.write_bytes(data)
    (folder/'assets').mkdir(exist_ok=True)
    (folder/'assets/termux-LICENSE.md').write_bytes(z.read(prefix+'LICENSE.md'))
print('Verified Termux v0.118.3 terminal emulator and Canvas renderer')
