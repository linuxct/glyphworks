package space.linuxct.glyphworks.toyengine

import java.io.File
import java.security.MessageDigest

/** Playable examples made entirely with the Toy builder. Open any one to see how it works. */
object ToySamples {
    class Sample(val name: String, val toy: Toy) {
        /** Stable, so seeding twice can never duplicate a toy. */
        val id: String = MessageDigest.getInstance("MD5").digest("glyphworks-sample:$name".toByteArray()).joinToString("") { "%02x".format(it) }
    }

    private const val MARKER_V1 = ".samples-v1"
    private const val MARKER_V2 = ".samples-v2"
    private const val MARKER_V3 = ".samples-v3"
    private const val AUTHOR = "GlyphWorks"

    /** Writes the starter toys once. Deleting one afterwards is permanent: they are not put back. */
    fun seedOnce(store: ToyStore, dir: File, nowSec: Long = System.currentTimeMillis() / 1000): Int {
        val latest = File(dir, MARKER_V3)
        if (latest.exists()) return 0
        val first = File(dir, MARKER_V1); val second = File(dir, MARKER_V2)
        val wanted = when {
            second.exists() -> withData()
            first.exists() -> withPhone() + withData()
            else -> all()
        }
        val existing = store.storedIds()
        var written = 0
        for (s in wanted) if (s.id !in existing && store.save(s.id, s.name, s.toy.copy(modified = nowSec))) written++
        dir.mkdirs()
        runCatching { first.writeText("1"); second.writeText("1"); latest.writeText("1") }
        return written
    }

    fun all(): List<Sample> = classic() + withPhone() + withData()

    private fun classic() = listOf(hopper(), snake(), rain(), focus(), breathe(), wheel(), heart(), tally())

    private fun withPhone() = listOf(marble(), compass(), shakeDice(), batteryRing(), tickTock(), reflex(), fireworks())
    private fun withData() = listOf(localWeather(), usdToEur(), cellSignal())

    // ---- drawing helpers -----------------------------------------------------------------------

    /** 13 rows of 13 characters: `#` full, `+` half, `.` off. Short rows are padded. */
    private fun art(vararg rows: String): ToyFrame {
        val pixels = ArrayList<Int>(); val overrides = HashMap<Int, Int>()
        for ((y, row) in rows.withIndex()) for ((x, c) in row.withIndex()) {
            val id = cellId(x, y)
            when (c) { '#' -> pixels.add(id); '+' -> { pixels.add(id); overrides[id] = 50 }; '-' -> { pixels.add(id); overrides[id] = 20 } }
        }
        return ToyFrame(pixels, 100, overrides)
    }

    /** A circle of radius [r] around the middle, one cell thick. */
    private fun circle(r: Int, level: Int = 100): ToyFrame {
        val ids = (0 until CELLS).filter {
            val dx = cellX(it) - 6.0; val dy = cellY(it) - 6.0
            Math.abs(Math.sqrt(dx * dx + dy * dy) - r) < 0.55
        }
        return ToyFrame(ids.sorted(), level)
    }

    private val EMPTY = ToyFrame()

    /** [n] one-dot polys round a circle of radius [r], clockwise from the top: a lookup table the toy can walk through. */
    private fun dots(n: Int, r: Double, tag: String, level: Int): String = (0 until n).joinToString("\n") { k ->
        val a = 2 * Math.PI * k / n
        val x = Math.round(6 + r * Math.sin(a)); val y = Math.round(6 - r * Math.cos(a))
        " poly(($x,$y),tag=\"$tag\",brightness=$level)"
    }

    /** Dice pips are 2x2 blocks, or a plus in the middle. */
    private fun pips(vararg at: Char): ToyFrame {
        val cells = HashSet<Int>()
        fun block(x: Int, y: Int) { for (dx in 0..1) for (dy in 0..1) cells.add(cellId(x + dx, y + dy)) }
        for (c in at) when (c) {
            'a' -> block(2, 2); 'b' -> block(9, 2); 'c' -> block(2, 9); 'd' -> block(9, 9)
            'e' -> block(2, 5); 'f' -> block(9, 5)
            'm' -> for ((x, y) in listOf(6 to 6, 5 to 6, 7 to 6, 6 to 5, 6 to 7)) cells.add(cellId(x, y))
        }
        return ToyFrame(cells.sorted(), 100)
    }

    private fun disc(r: Double, level: Int): ToyFrame =
        ToyFrame((0 until CELLS).filter { val dx = cellX(it) - 6.0; val dy = cellY(it) - 6.0; dx * dx + dy * dy <= r * r }.sorted(), level)

    // ---- the toys ------------------------------------------------------------------------------

    /** A one-button runner: jump the cacti. Polys, tags, collisions, a Hold loop for the jump, an Async loop for the world. */
    private fun hopper() = Sample("Hopper", Toy(
        author = AUTHOR,
        code = """
def on_start():
 game_mode(True)
 gap=5
 score=0
 air=0
 poly((2,11),(10,11),brightness=35)
 d=poly((2,10),(2,9))
 sc=poly((1,1),(1,1),brightness=60)
 while every_bg(0.08,True):
  gap=gap-1
  if gap<=0:
   poly((13,10),(13,10-random(0,1)),tag="c")
   gap=random(7,12)
  for c in polys("c"):
   c.move(-1,0)
   if c.x<0:
    c.destroy()
    score=score+1
    sc.destroy()
    sc=poly((1,1),(1+score%11,1),brightness=60)
   elif c.collided_with(d):
    stop()
def on_press():
 if air==0:
  air=1
  t=0
  while every(0.07,t<7):
   t=t+1
   d.set_pos(2,10-t*(7-t)//4)
  air=0
""".trimIndent().let { canonical(it) },
    ))

    /** One button turns right. Tags, Async loop, collision with itself, arithmetic for the walls, random food. */
    private fun snake() = Sample("Snake", Toy(
        author = AUTHOR,
        code = """
def on_start():
 game_mode(True)
 x=4
 y=6
 dx=1
 dy=0
 len=3
 n=0
 fx=8
 fy=6
 fd=poly((8,6),brightness=60)
 while every_bg(0.28,True):
  x=x+dx
  y=y+dy
  if (x-6)*(x-6)+(y-6)*(y-6)>30:
   stop()
  if x==fx and y==fy:
   len=len+1
   fd.set_pos(-5,-5)
  h=poly((x,y),tag="s")
  if h.collided:
   stop()
  n=n+1
  if n>len:
   cut=1
   for s in polys("s"):
    if cut==1:
     s.destroy()
     cut=0
  if fd.x<0:
   fx=random(3,9)
   fy=random(3,9)
   fd.set_pos(fx,fy)
def on_press():
 t=dx
 dx=-dy
 dy=t
""".trimIndent().let { canonical(it) },
    ))

    /** Weather that never repeats: two Async loops, many short-lived polys, a lightning frame. Press for a downpour. */
    private fun rain() = Sample("Rain", Toy(
        author = AUTHOR,
        framedata = mapOf(
            "none" to EMPTY,
            "bolt" to art(
                ".....##......", "....##.......", "...##........", "....###......", ".....##......",
                "......##.....", ".....##......", "....##.......", "...#.........",
            ).let { f -> f.copy(overrides = f.overrides + f.pixels.associateWith { 45 }) },
        ),
        code = """
def on_start():
 heavy=0
 flash=0
 while every_bg(0.11,True):
  x=random(3,9)
  poly((x,-1),(x,0),tag="d")
  if heavy==1:
   x=random(3,9)
   poly((x,-2),(x,-1),tag="d")
  if flash==1:
   show_frame("none")
   flash=0
  elif random(1,50)==1:
   show_frame("bolt")
   flash=1
 while every_bg(0.09,True):
  for r in polys("r"):
   r.destroy()
  for d in polys("d"):
   d.move(0,1)
   if d.y>10:
    poly((d.x-1,11),(d.x+1,11),tag="r",brightness=30)
    d.destroy()
def on_press():
 heavy=1-heavy
""".trimIndent().let { canonical(it) },
    ))

    /** A 25-minute focus timer: the bar shrinks, the ring glows when it's over. Press to start or cancel. */
    private fun focus() = Sample("Focus", Toy(
        author = AUTHOR,
        framedata = mapOf(
            "none" to EMPTY,
            "idle" to circle(5, 25),
            "glow" to ToyFrame((circle(5).pixels + circle(4).pixels).distinct().sorted(), 100, circle(4).pixels.associateWith { 45 }),
        ),
        animation = mapOf("done" to ToyAnimation(listOf("idle", "glow"), 0.45)),
        code = """
def on_start():
 run=0
 fin=0
 sessions=0
 dots=poly((-3,-3))
 show_frame("idle")
def on_press():
 if fin==1:
  fin=0
  show_frame("idle")
 elif run==1:
  run=0
 else:
  run=1
  t=0
  w=11
  bar=poly((1,6),(11,6))
  while every(1.0,run==1 and t<1500):
   t=t+1
   if t%137==0:
    w=w-1
    bar.destroy()
    if w>0:
     bar=poly((1,6),(1+w,6))
  bar.destroy()
  if t>=1500:
   run=0
   fin=1
   sessions=sessions+1
   dots.destroy()
   dots=poly((1,2),(1+sessions%9,2),brightness=50)
   play_anim("done")
  else:
   show_frame("idle")
""".trimIndent().let { canonical(it) },
    ))

    /** Box breathing, 4-4-4-4. One Async loop as a clock for animations. */
    private fun breathe() = Sample("Breathe", Toy(
        author = AUTHOR,
        framedata = mapOf("r1" to circle(1), "r2" to circle(2), "r3" to circle(3), "r4" to circle(4), "r5" to circle(5)),
        animation = mapOf(
            "in" to ToyAnimation(listOf("r1", "r2", "r3", "r4", "r5"), 0.8, loop = false),
            "out" to ToyAnimation(listOf("r5", "r4", "r3", "r2", "r1"), 0.8, loop = false),
        ),
        code = """
def on_start():
 c=0
 while every_bg(0.1,True):
  c=c+1
  if c==1:
   play_anim("in")
  elif c==41:
   show_frame("r5")
  elif c==81:
   play_anim("out")
  elif c==121:
   show_frame("r1")
  elif c>=160:
   c=0
""".trimIndent().let { canonical(it) },
    ))

    private val RING = listOf(6 to 1, 8 to 2, 10 to 4, 11 to 6, 10 to 8, 8 to 10, 6 to 11, 4 to 10, 2 to 8, 1 to 6, 2 to 4, 4 to 2)

    /** A fortune wheel with a comet tail. Press to spin; it slows down and lands on a random place and blinks. */
    private fun wheel(): Sample {
        val frames = LinkedHashMap<String, ToyFrame>()
        frames["none"] = EMPTY
        for (i in 0 until 12) {
            val head = RING[i]; val t1 = RING[(i + 11) % 12]; val t2 = RING[(i + 10) % 12]
            val ids = listOf(head, t1, t2).map { cellId(it.first, it.second) }
            frames["w$i"] = ToyFrame(ids.sorted(), 100, mapOf(ids[1] to 40, ids[2] to 15))
        }
        fun chain(indent: String) = (0 until 12).joinToString("\n") { i ->
            "$indent${if (i == 0) "if" else "elif"} i==$i:\n$indent show_frame(\"w$i\")"
        }
        return Sample("Wheel", Toy(
            author = AUTHOR,
            framedata = frames,
            code = canonical("""
def on_start():
 i=0
 busy=0
 show_frame("w0")
def on_press():
 if busy==0:
  busy=1
  extra=random(0,11)
  slow=random(1,3)
  c=0
  while every(0.05,slow<14):
   adv=0
   if extra>0:
    extra=extra-1
    adv=1
   else:
    c=c+1
    if c>=slow:
     c=0
     slow=slow+1
     adv=1
   if adv==1:
    i=(i+1)%12
${chain("    ")}
  k=0
  while every(0.15,k<7):
   k=k+1
   if k%2==0:
    show_frame("none")
   else:
${chain("    ")}
  wait(1.5)
  busy=0
""".trimIndent()),
        ))
    }

    /** A heartbeat made of three frames and one animation. Press to quicken it. */
    private fun heart() = Sample("Heart", Toy(
        author = AUTHOR,
        framedata = mapOf(
            "s" to art("", "", "", "", "....##.##....", "....#####....", ".....###.....", "......#......"),
            "m" to art("", "", "...##...##...", "..#########..", "..#########..", "...#######...", "....#####....", ".....###.....", "......#......"),
            "l" to art("", "", "..###...###..", ".###########.", ".###########.", ".###########.", "..#########..", "...#######...", "....#####....", ".....###.....", "......#......"),
        ),
        animation = mapOf("beat" to ToyAnimation(listOf("s", "l", "s", "m", "s", "s", "s", "s", "s", "s"), 0.12)),
        code = canonical("""
def on_start():
 fast=0
 play_anim("beat")
def on_press():
 if fast==0:
  fast=1
  play_anim("beat",0.06,True)
 else:
  fast=0
  play_anim("beat")
""".trimIndent()),
    ))

    /** A tally counter: every press adds a dot; the newest is bright. Arithmetic lays out the grid. */
    private fun tally() = Sample("Tally", Toy(
        author = AUTHOR,
        code = canonical("""
def on_start():
 game_mode(True)
 n=0
 px=0
 py=0
def on_press():
 if n>=63:
  for p in polys():
   p.destroy()
  n=0
 else:
  if n>0:
   cur.destroy()
   poly((px,py),brightness=35)
  px=2+n%9
  py=3+n//9
  cur=poly((px,py))
  n=n+1
""".trimIndent()),
    ))

    // ---- the toys that use the phone ------------------------------------------------------------

    /** Tilt the phone and the marble rolls; shake it and it jumps. Press to bring it back to the middle. */
    private fun marble() = Sample("Marble", Toy(
        author = AUTHOR,
        code = """
def on_start():
 px=6.0
 py=6.0
 vx=0.0
 vy=0.0
 poly((6,0),(9,1),(11,3),(12,6),(11,9),(9,11),(6,12),(3,11),(1,9),(0,6),(1,3),(3,1),(6,0),brightness=18)
 m=poly((6,6))
 while every_bg(0.05,True):
  vx=(vx+tilt_x()/260)*0.95
  vy=(vy-tilt_y()/260)*0.95
  if shaken():
   vx=random(-2.0,2.0)
   vy=random(-2.0,2.0)
  nx=px+vx
  if (nx-6)*(nx-6)+(py-6)*(py-6)>20:
   vx=-vx*0.6
  else:
   px=nx
  ny=py+vy
  if (px-6)*(px-6)+(ny-6)*(ny-6)>20:
   vy=-vy*0.6
  else:
   py=ny
  m.set_pos(px,py)
def on_press():
 px=6.0
 py=6.0
 vx=0.0
 vy=0.0
""".trimIndent().let { canonical(it) },
    ))

    /** The needle always points at north, whichever way you turn the phone. Its dim tail points south. */
    private fun compass() = Sample("Compass", Toy(
        author = AUTHOR,
        code = ("""
def on_start():
""" + dots(24, 5.0, "r", 14) + """
 while every_bg(0.1,True):
  k=((360-heading())*24+180)//360%24
  i=0
  for r in polys("r"):
   if i==k:
    tx=r.x
    ty=r.y
   if i==(k+12)%24:
    ux=r.x
    uy=r.y
   i=i+1
  for o in polys("n"):
   o.destroy()
  poly((6,6),(ux,uy),tag="n",brightness=25)
  poly((6,6),(tx,ty),tag="n")
""").trimIndent().let { canonical(it) },
    ))

    /** Shake to roll, or press. The faces are frames; the tumble is a Hold loop that slows nothing and shows six numbers. */
    private fun shakeDice() = Sample("Shake Dice", Toy(
        author = AUTHOR,
        framedata = mapOf(
            "d1" to pips('m'), "d2" to pips('a', 'd'), "d3" to pips('a', 'm', 'd'), "d4" to pips('a', 'b', 'c', 'd'),
            "d5" to pips('a', 'b', 'm', 'c', 'd'), "d6" to pips('a', 'b', 'e', 'f', 'c', 'd'),
        ),
        code = """
def on_start():
 go=0
 show_frame("d6")
def on_press():
 go=1
def on_tick():
 if shaken() or go==1:
  go=0
  n=0
  while every(0.07,n<10):
   n=n+1
   r=random(1,6)
   if r==1:
    show_frame("d1")
   elif r==2:
    show_frame("d2")
   elif r==3:
    show_frame("d3")
   elif r==4:
    show_frame("d4")
   elif r==5:
    show_frame("d5")
   else:
    show_frame("d6")
""".trimIndent().let { canonical(it) },
    ))

    /** Your battery as a ring that fills clockwise. Dims itself in the dark, and breathes in the middle while charging. */
    private fun batteryRing() = Sample("Battery Ring", Toy(
        author = AUTHOR,
        code = ("""
def on_start():
 ph=0
""" + dots(12, 5.0, "r", 14) + """
 while every_bg(0.5,True):
  b=100
  if light()<15:
   b=25
  lv=battery()//9
  for q in polys("f"):
   q.destroy()
  for c in polys("c"):
   c.destroy()
  i=0
  for r in polys("r"):
   if i<=lv:
    poly((r.x,r.y),tag="f",brightness=b)
   i=i+1
  ph=1-ph
  if charging() and ph==1:
   poly((5,5),(7,7),tag="c",brightness=b)
   poly((5,7),(7,5),tag="c",brightness=b)
  if battery()<15 and ph==1:
   poly((6,5),(6,7),tag="c",brightness=b)
""").trimIndent().let { canonical(it) },
    ))

    /** An analog clock from the phone's clock: the hour hand is short, the minute hand long, the second is a dot. */
    private fun tickTock() = Sample("Tick Tock", Toy(
        author = AUTHOR,
        code = ("""
def on_start():
""" + dots(24, 5.0, "r", 16) + "\n" + dots(24, 3.0, "i", 0) + """
 while every_bg(0.5,True):
  s=now_second()*24//60
  m=now_minute()*24//60
  h=(now_hour()%12)*2+now_minute()//30
  i=0
  for r in polys("r"):
   if i==s:
    sx=r.x
    sy=r.y
   if i==m:
    mx=r.x
    my=r.y
   i=i+1
  i=0
  for q in polys("i"):
   if i==h:
    hx=q.x
    hy=q.y
   i=i+1
  for o in polys("h"):
   o.destroy()
  poly((6,6),(mx,my),tag="h",brightness=60)
  poly((6,6),(hx,hy),tag="h")
  poly((sx,sy),tag="h")
""").trimIndent().let { canonical(it) },
    ))

    /** A reaction test. Press to start, wait for the light, press again. The bar is how fast you were; the dot is your best. */
    private fun reflex() = Sample("Reflex", Toy(
        author = AUTHOR,
        framedata = mapOf("idle" to circle(5, 25), "wait" to pips('m'), "go" to disc(5.5, 100), "bad" to ToyFrame(
            (0 until CELLS).filter { val x = cellX(it); val y = cellY(it); Math.abs(x - y) <= 1 && x in 2..10 || Math.abs(x + y - 12) <= 1 && x in 2..10 }.sorted(), 100)),
        code = """
def on_start():
 game_mode(True)
 st=0
 due=0.0
 t0=0.0
 bestw=0
 bar=poly((-5,-5))
 show_frame("idle")
 while every_bg(0.05,True):
  if st==1 and elapsed()>=due:
   st=2
   t0=elapsed()
   show_frame("go")
  if st==2 and elapsed()-t0>1.5:
   st=0
   show_frame("idle")
  if st==3 and elapsed()-t0>1.0:
   st=0
   show_frame("idle")
def on_press():
 if st==0:
  st=1
  bar.destroy()
  due=elapsed()+random(1.0,3.5)
  show_frame("wait")
 elif st==1:
  st=3
  t0=elapsed()
  show_frame("bad")
 elif st==2:
  w=max(1,12-(elapsed()-t0)*10)
  bar.destroy()
  bar=poly((1,11),(1+w,11))
  if w>bestw:
   bestw=w
   poly((1+w,9),brightness=60,tag="b")
  st=0
  show_frame("idle")
""".trimIndent().let { canonical(it) },
    ))

    /** Shake the phone, or press: a burst of eight sparks that fly apart and fade out. */
    private fun fireworks() = Sample("Fireworks", Toy(
        author = AUTHOR,
        code = """
def on_start():
 go=0
 age=99
 while every_bg(0.1,True):
  if shaken() or go==1:
   go=0
   age=0
   for o in polys():
    o.destroy()
   cx=random(4,8)
   cy=random(4,8)
   poly((cx,cy),tag="u")
   poly((cx,cy),tag="d")
   poly((cx,cy),tag="l")
   poly((cx,cy),tag="r")
   poly((cx,cy),tag="a")
   poly((cx,cy),tag="b")
   poly((cx,cy),tag="c")
   poly((cx,cy),tag="e")
  age=age+1
  if age<7:
   for p in polys("u"):
    p.move(0,-1)
   for p in polys("d"):
    p.move(0,1)
   for p in polys("l"):
    p.move(-1,0)
   for p in polys("r"):
    p.move(1,0)
   for p in polys("a"):
    p.move(-1,-1)
   for p in polys("b"):
    p.move(1,-1)
   for p in polys("c"):
    p.move(-1,1)
   for p in polys("e"):
    p.move(1,1)
   for o in polys():
    if (o.x-6)*(o.x-6)+(o.y-6)*(o.y-6)>40:
     o.destroy()
  elif age==7:
   for o in polys():
    o.destroy()
def on_press():
 go=1
""".trimIndent().let { canonical(it) },
    ))

    // ---- live readings -------------------------------------------------------------------------

    /** Current local temperature in whole degrees. Below freezing is a valid reading. */
    private fun localWeather() = Sample("Local Weather (°C)", Toy(
        author = AUTHOR,
        framedata = mapOf("waiting" to art(
            "", "", ".....###.....", "....#...#....", "...#.....##..", "..#........#.",
            ".#.........#.", ".#.........#.", "..#########..", "", "....+.+.+....",
        )),
        code = canonical("""
def on_start():
 show_frame("waiting")
 while every_bg(1.0,True):
  celsius=system_read("weather.temperature_c",-999)
  if celsius==-999:
   show_frame("waiting")
  else:
   show_number(celsius,0)
""".trimIndent()),
    ))

    /** Euros per US dollar. The loop reads the latest result, not a new request each second. */
    private fun usdToEur() = Sample("USD to EUR", Toy(
        author = AUTHOR,
        framedata = mapOf("waiting" to art(
            "", "", "......####...", ".....#.......", "...######....", "....#........",
            "...######....", ".....#.......", "......####...", "", "....+.+.+....",
        )),
        code = canonical("""
def on_start():
 show_frame("waiting")
 while every_bg(1.0,True):
  euros=web_json("${ToySources.RATE_URL}","rates.EUR",-1)
  if euros<0:
   show_frame("waiting")
  else:
   show_number(euros,2)
""".trimIndent()),
    ))

    /** Five editable signal levels. Zero bars and an unavailable reading are different states. */
    private fun cellSignal(): Sample {
        val scale = art(
            "", "..........#..", "..........#..", "........#.#..", "........#.#..",
            "......#.#.#..", "......#.#.#..", "....#.#.#.#..", "....#.#.#.#..",
            "..#.#.#.#.#..", "..#.#.#.#.#..",
        )
        fun bars(n: Int) = scale.copy(overrides = scale.pixels.filter { cellX(it) > 2 * n }.associateWith { 18 })
        return Sample("Cell Signal", Toy(
            author = AUTHOR,
            framedata = mapOf(
                "waiting" to art(
                    "", "", "...#.....#...", "..#..#.#..#..", ".#..#...#..#.", ".#..#.#.#..#.",
                    "..#..###..#..", "...#..#..#...", "......#......", "", "....+.+.+....",
                ),
                "one" to bars(1), "two" to bars(2), "three" to bars(3), "four" to bars(4), "five" to scale,
            ),
            code = canonical("""
def on_start():
 show_frame("waiting")
 while every_bg(1.0,True):
  bars=system_read("cell.bars",-1)
  if bars<0:
   show_frame("waiting")
  elif bars==0:
   show_number(0,0)
  elif bars==1:
   show_frame("one")
  elif bars==2:
   show_frame("two")
  elif bars==3:
   show_frame("three")
  elif bars==4:
   show_frame("four")
  else:
   show_frame("five")
""".trimIndent()),
        ))
    }

    /** Authored for people to read, stored the way the editor stores it. */
    private fun canonical(code: String): String = ToyCode.serialize(ToyCode.parse(code))
}
