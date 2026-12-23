// SPDX-License-Identifier: GPL-3.0-or-later
package main

import (
	"fmt"
	"io"
	"os"
	"time"

	"github.com/blacktop/go-plist"
)

// Watch7,1 24S118 writes the trigger date when mobiletimerd fires a timer.
// Check the individual entry too: the trigger date survives dismissal.
func watchTimerEvent(data []byte) (time.Time, error) {
	var domain struct {
		MTTimerLastTriggerDate time.Time
		MTTimers               struct {
			MTTimers []map[string]struct {
				MTTimerFiredDate     time.Time
				MTTimerDismissedDate time.Time
			}
		}
	}
	if _, err := plist.Unmarshal(data, &domain); err != nil {
		return time.Time{}, err
	}
	trigger := domain.MTTimerLastTriggerDate

	for _, entry := range domain.MTTimers.MTTimers {
		t := entry["$MTTimer"]
		if !trigger.IsZero() && t.MTTimerFiredDate.Sub(trigger).Abs() < time.Second && t.MTTimerDismissedDate.Before(t.MTTimerFiredDate) {
			return trigger, nil
		}
	}
	return time.Time{}, nil
}

func watchTimerCmd() error {
	data, err := io.ReadAll(io.LimitReader(os.Stdin, 1<<20))
	if err != nil {
		return err
	}
	trigger, err := watchTimerEvent(data)
	if err != nil {
		return err
	}
	if !trigger.IsZero() {
		fmt.Println(trigger.UnixMilli())
	}
	return nil
}
