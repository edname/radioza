package relay

import (
	"time"
)

// rateMeter – tikras srauto greitis; pirmos 8 s praleidžiamos (stotys prisijungus siunčia savo buferį greičiau).
type rateMeter struct {
	start      time.Time
	markAt     time.Time
	markBytes  int64
	bytes      int64
	bytesPerSc float64
}

func (m *rateMeter) add(n int, now time.Time) {
	if m.start.IsZero() {
		m.start = now
	}
	m.bytes += int64(n)
	if now.Sub(m.start) < 8*time.Second {
		return
	}
	if m.markAt.IsZero() {
		m.markAt, m.markBytes = now, m.bytes
		return
	}
	if d := now.Sub(m.markAt); d >= 5*time.Second {
		m.bytesPerSc = float64(m.bytes-m.markBytes) / d.Seconds()
	}
}

func (m *rateMeter) perSec() float64 { return m.bytesPerSc }
