package com.eclipse.verification;

import com.eclipse.domain.post.repository.jpa.PostRepository;
import com.eclipse.domain.post.dto.PostResponseDto;
import org.springframework.transaction.annotation.Transactional;

/** 부수적인 조회수 증가/검색 저장소를 제외한 검증용 게시글 조회 서비스. 실제 JPA/프록시를 사용한다. */
public class ReadProbeService {
    private final PostRepository posts;
    public ReadProbeService(PostRepository posts){this.posts=posts;}
    @Transactional(readOnly=true)
    public PostResponseDto read(Long id){return PostResponseDto.from(posts.findById(id).orElseThrow());}
}
