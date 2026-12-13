// The 4a Pro proportions come from DeviceBack in GlyphCanvas.kt.
// Draw the same 13×13 frames the app uses, including its circular panel mask.
import { copyFileSync, mkdtempSync, readFileSync, rmSync } from 'node:fs'
import { execFileSync } from 'node:child_process'
import { fileURLToPath } from 'node:url'

process.chdir(fileURLToPath(new URL('../', import.meta.url)))
const frames = JSON.parse(readFileSync('docs/designs/liftoff.json')).variants.bellsprout.frames
const golden = name => readFileSync(`app/src/test/resources/goldens/${name}.txt`, 'utf8')
  .replaceAll('\n', '').replaceAll(' ', '0').replaceAll('.', '1').replaceAll('+', '1').replaceAll('#', '2')

function matrix(cells, cx, cy, step) {
  const size = step * .8
  const pixels = []
  for (let i = 0; i < 169; i++) {
    const x = i % 13 - 6, y = Math.floor(i / 13) - 6
    if (x*x + y*y > 6.5*6.5) continue
    const light = ['#242526', '#999b9b', 'white', '#393b3b'][cells[i]]
    pixels.push(`<rect x="${x*step-size/2}" y="${y*step-size/2}" rx="${size*.2}" width="${size}" height="${size}" fill="${light}"/>`)
  }
  return `<g transform="translate(${cx} ${cy})">${pixels.join('')}</g>`
}

const toys = ['clock_13_1234_t0', 'weather_13_partly_cloudy', 'dice_13_face5']
const small = toys.map((name, i) => matrix(golden(name), 117 + 121*i, 300, 7.1)).join('')
function graphic(frame) {
  return `<svg xmlns="http://www.w3.org/2000/svg" width="1024" height="500">
    <defs>
      <linearGradient id="body" x2="1" y2="1">
        <stop stop-color="#f2faf8"/><stop offset="1" stop-color="#90a5a4"/>
      </linearGradient>
      <linearGradient id="plate" x2=".8" y2="1">
        <stop stop-color="#919f9e"/><stop offset="1" stop-color="#dbe4e3"/>
      </linearGradient>
      <radialGradient id="glass" cx=".35" cy=".35">
        <stop stop-color="#3a4647"/><stop offset="1" stop-color="#111416"/>
      </radialGradient>
    </defs>
    <rect width="1024" height="500" fill="#080909"/>
    <text x="65" y="215" font-family="'NType 82'" font-size="70" fill="white">GlyphWorks</text>
    ${small}
    <g transform="translate(476 101) rotate(-10 260 195)">
      <rect width="540" height="1140" rx="92" fill="url(#body)"/>
      <rect x="24" y="24" width="492" height="370" rx="86" fill="url(#plate)" stroke="#778685" stroke-width="3"/>
      <g fill="#4a5353">
        <circle cx="112" cy="123" r="61"/>
        <circle cx="112" cy="123" r="42" fill="url(#glass)"/>
        <rect x="51" y="233" width="227" height="120" rx="55"/>
        <circle cx="227" cy="91" r="20"/>
        <circle cx="230" cy="153" r="21"/>
        <rect x="327" y="330" width="119" height="31" rx="15"/>
      </g>
      <rect x="468" y="265" width="28" height="28" rx="6" fill="#f33726"/>
      <circle cx="385" cy="163" r="109" fill="#090909" stroke="#828f90" stroke-width="3"/>
      ${matrix(frame.cells, 385, 163, 13.9)}
    </g>
  </svg>`
}
execFileSync('rsvg-convert', ['-o', 'art/play-feature-graphic.png'], { input: graphic(frames[0]) })

// On GitHub the same artwork loops at the speed set in the sample.
const temp = mkdtempSync('art/.frames-')
try {
  const sequence = frames.map((frame, i) => {
    const file = `${temp}/${i}.png`
    execFileSync('rsvg-convert', ['-o', file], { input: graphic(frame) })
    return file
  })
  execFileSync('magick', ['-delay', String(frames[0].durationMs / 10), ...sequence,
    '-loop', '0', '+dither', '-layers', 'Optimize', 'art/liftoff.gif'])
} finally {
  rmSync(temp, { recursive: true })
}
copyFileSync('art/play-feature-graphic.png', 'fastlane/metadata/android/en-US/images/featureGraphic.png')
