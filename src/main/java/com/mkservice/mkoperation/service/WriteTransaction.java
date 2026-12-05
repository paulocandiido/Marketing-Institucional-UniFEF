package com.mkservice.mkoperation.service;

import java.util.function.Supplier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Starts only the short persistence phase after expensive media preparation. */
@Service
public class WriteTransaction {
    @Transactional(readOnly=true) public <T>T read(Supplier<T> work){return work.get();}
    @Transactional public <T>T execute(Supplier<T> work){return work.get();}
}
