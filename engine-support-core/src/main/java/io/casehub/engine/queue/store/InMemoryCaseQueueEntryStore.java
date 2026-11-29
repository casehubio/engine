/*
 * Copyright 2026-Present The Case Hub Authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.casehub.engine.queue.store;

import io.casehub.engine.queue.model.CaseQueueEntry;
import io.casehub.engine.queue.model.QueueEntryStatus;
import io.casehub.engine.queue.spi.CaseQueueEntryStore;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class InMemoryCaseQueueEntryStore implements CaseQueueEntryStore {

  private final ConcurrentHashMap<UUID, CaseQueueEntry> store = new ConcurrentHashMap<>();

  @Override
  public CaseQueueEntry save(CaseQueueEntry entry) {
    store.put(entry.getId(), entry.deepCopy());
    return entry;
  }

  @Override
  public CaseQueueEntry upsertByCaseAndView(CaseQueueEntry entry) {
    Optional<CaseQueueEntry> existing = findByCaseAndView(entry.getCaseId(), entry.getViewId());
    if (existing.isPresent()) {
      // Update the stored copy directly, then return a detached copy
      CaseQueueEntry stored =
          store.values().stream()
              .filter(
                  e ->
                      e.getCaseId().equals(entry.getCaseId())
                          && e.getViewId().equals(entry.getViewId()))
              .findFirst()
              .orElseThrow();
      stored.setViewName(entry.getViewName());
      stored.setTenancyId(entry.getTenancyId());
      return stored.deepCopy();
    }
    return save(entry);
  }

  @Override
  public Optional<CaseQueueEntry> findById(UUID id) {
    return Optional.ofNullable(store.get(id)).map(CaseQueueEntry::deepCopy);
  }

  @Override
  public Optional<CaseQueueEntry> findByCaseAndView(UUID caseId, UUID viewId) {
    return store.values().stream()
        .filter(e -> e.getCaseId().equals(caseId) && e.getViewId().equals(viewId))
        .map(CaseQueueEntry::deepCopy)
        .findFirst();
  }

  @Override
  public List<CaseQueueEntry> findByView(UUID viewId, String tenancyId) {
    return store.values().stream()
        .filter(e -> e.getViewId().equals(viewId) && tenancyId.equals(e.getTenancyId()))
        .map(CaseQueueEntry::deepCopy)
        .toList();
  }

  @Override
  public List<CaseQueueEntry> findByCaseId(UUID caseId) {
    return store.values().stream()
        .filter(e -> e.getCaseId().equals(caseId))
        .map(CaseQueueEntry::deepCopy)
        .toList();
  }

  @Override
  public long countByView(UUID viewId, String tenancyId) {
    return store.values().stream()
        .filter(e -> e.getViewId().equals(viewId) && tenancyId.equals(e.getTenancyId()))
        .count();
  }

  @Override
  public boolean delete(UUID id) {
    return store.remove(id) != null;
  }

  @Override
  public void deleteByCaseId(UUID caseId) {
    store.values().removeIf(e -> e.getCaseId().equals(caseId));
  }

  @Override
  public synchronized Optional<CaseQueueEntry> claimIfPending(UUID entryId, String userId) {
    CaseQueueEntry entry = store.get(entryId);
    if (entry == null || entry.getStatus() != QueueEntryStatus.PENDING) {
      return Optional.empty();
    }
    entry.setStatus(QueueEntryStatus.CLAIMED);
    entry.setAssignedTo(userId);
    entry.setClaimedAt(Instant.now());
    return Optional.of(entry.deepCopy());
  }
}
