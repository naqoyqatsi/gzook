package api

import (
	"context"
	"sync"

	"gzook/server/internal/store"
)

// Meter collects data volumes in memory until they are saved.
type Meter struct {
	mu      sync.Mutex
	volumes map[string]store.Traffic
}

func NewMeter() *Meter { return &Meter{volumes: map[string]store.Traffic{}} }

func (m *Meter) add(family string, t store.Traffic) {
	m.mu.Lock()
	defer m.mu.Unlock()
	sum := m.volumes[family]
	sum.In += t.In
	sum.Out += t.Out
	sum.Relay += t.Relay
	m.volumes[family] = sum
}

// CountRelay adds relayed audio.
func (m *Meter) CountRelay(family string, bytes int) {
	m.add(family, store.Traffic{Relay: int64(bytes)})
}

func (m *Meter) take() map[string]store.Traffic {
	m.mu.Lock()
	defer m.mu.Unlock()
	volumes := m.volumes
	m.volumes = map[string]store.Traffic{}
	return volumes
}

// SaveTraffic writes the collected volumes to the database. If that fails they
// are kept for the next time.
func (s *Server) SaveTraffic(ctx context.Context) error {
	volumes := s.meter.take()
	if len(volumes) == 0 {
		return nil
	}
	err := s.store.AddTraffic(ctx, volumes)
	if err != nil {
		for family, t := range volumes {
			s.meter.add(family, t)
		}
	}
	return err
}
