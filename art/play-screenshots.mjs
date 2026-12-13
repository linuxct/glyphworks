// Run with Node from the checkout. Needs librsvg and the NType 82 font.
// A 9:16 Play layout holds the complete 1260×2800 capture at 1:1.
import { readFileSync, mkdirSync } from 'node:fs'
import { execFileSync } from 'node:child_process'
import { fileURLToPath } from 'node:url'

process.chdir(fileURLToPath(new URL('../', import.meta.url)))
const out = 'fastlane/metadata/android/en-US/images/phoneScreenshots'
const alternates = 'fastlane/alternates'
mkdirSync(out, { recursive: true })
mkdirSync(alternates, { recursive: true })

const pages = [
  ['dino', 'Dino Run on the', 'back of your phone'],
  ['weather', 'The weather with', 'your screen off'],
  ['liftoff', 'Draw an animation', 'frame by frame'],
  ['rocket', 'Play it alongside', 'your Glyph Toys'],
  ['fastheart', 'Press once and it', 'beats twice as fast'],
  ['heartblocks', 'Change what the', 'button does'],
  ['share', 'Share toys with', 'your friends'],
  ['dark-mode', 'Your toy library', 'in dark mode', 'showcase'],
]

function render(destination, name, first, second, capture = name) {
  const png = readFileSync(`art/screenshots/${capture}.png`)
  if (png.readUInt32BE(16) !== 1260 || png.readUInt32BE(20) !== 2800)
    throw Error(`Unexpected capture dimensions for ${name}`)
  const svg = `<svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink" width="1890" height="3360">
    <defs>
      <pattern id="grid" width="80" height="80" patternUnits="userSpaceOnUse" x="25" y="0">
        <rect x="10" y="10" width="60" height="60" rx="12" fill="#262b2c"/>
      </pattern>
    </defs>
    <rect width="1890" height="3360" fill="#0b0c0d"/>
    <circle cx="945" cy="1880" r="1180" fill="url(#grid)"/>
    <g text-anchor="middle" font-family="'NType 82'" font-size="154" fill="#f4f9f8">
      <text x="945" y="195">${first}</text>
      <text x="945" y="357">${second}</text>
    </g>
    <rect x="293" y="444" width="1304" height="2844" rx="28" fill="#0b0c0d" stroke="#424849" stroke-width="4"/>
    <image x="315" y="466" width="1260" height="2800" xlink:href="data:image/png;base64,${png.toString('base64')}"/>
  </svg>`
  execFileSync('rsvg-convert', ['-o', destination], { input: svg })
}

for (const [i, page] of pages.entries())
  render(`${out}/0${i + 1}-${page[0]}.png`, ...page)

// Keep optional artwork outside the eight phone slots read by fastlane.
render(`${alternates}/08-ambient.png`, 'ambient', 'A clock when your', 'phone’s face down')
