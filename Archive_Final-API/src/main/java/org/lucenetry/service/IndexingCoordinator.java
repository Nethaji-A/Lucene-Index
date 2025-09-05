package org.lucenetry.service;

import org.springframework.stereotype.Component;

import java.util.concurrent.locks.ReentrantLock;

@Component
public class IndexingCoordinator {
    private final ReentrantLock lock = new ReentrantLock();

    public void withExclusive(Runnable r) {
        lock.lock();
        try {
            r.run();
        } finally {
            lock.unlock();
        }
    }

    public boolean tryExclusive(Runnable r) {
        if (lock.tryLock()) {
            try { r.run(); return true; }
            finally { lock.unlock(); }
        }
        return false;
    }

    public boolean isBusy() {
        return lock.isLocked();
    }
}

