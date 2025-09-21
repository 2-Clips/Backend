package com.eclipse.domain.quiz.service;

import com.eclipse.domain.course.entity.Course;
import com.eclipse.domain.course.repository.CourseRepository;
import com.eclipse.domain.member.entity.Member;
import com.eclipse.domain.member.repository.MemberRepository;
import com.eclipse.domain.quiz.dto.QuizCreateRequestDto;
import com.eclipse.domain.quiz.dto.QuizResponseDto;
import com.eclipse.domain.quiz.dto.QuizUpdateRequestDto;
import com.eclipse.domain.quiz.entity.Quiz;
import com.eclipse.domain.quiz.repository.QuizRepository;
import com.eclipse.global.exception.ApiException;
import com.eclipse.global.response.ErrorCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;

import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class QuizService {

    private final MemberRepository memberRepository;
    private final CourseRepository courseRepository;
    private final QuizRepository quizRepository;

    @Transactional
    public QuizResponseDto createQuiz(Long memberId, Long courseId, QuizCreateRequestDto requestDto) {
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new ApiException(ErrorCode.MEMBER_NOT_FOUND, "사용자를 찾을 수 없습니다."));

        Course course = courseRepository.findById(courseId)
                .orElseThrow(() -> new ApiException(ErrorCode.COURSE_NOT_FOUND, "과목을 찾을 수 없습니다."));

        requestDto.setCourseId(course.getId());
        Quiz quiz = requestDto.toEntity(member, course);
        Quiz savedQuiz = quizRepository.save(quiz);
        return new QuizResponseDto(savedQuiz.getId(), savedQuiz.getCourse().getName(), savedQuiz.getQuestion(), savedQuiz.getAnswer(), savedQuiz.getChoice1(), savedQuiz.getChoice2(), savedQuiz.getChoice3(), savedQuiz.getChoice4(), savedQuiz.getChoice5());
    }

    @Transactional
    public QuizResponseDto updateQuiz(Long memberId, Long quizId, QuizUpdateRequestDto requestDto) {

        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new ApiException(ErrorCode.MEMBER_NOT_FOUND, "사용자를 찾을 수 없습니다."));

        Quiz quiz = quizRepository.findById(quizId)
                .orElseThrow(() -> new ApiException(ErrorCode.QNA_NOT_FOUND, "퀴즈를 찾을 수 없습니다."));

        if(!quiz.getMember().getId().equals(member.getId())) {
            throw new IllegalArgumentException("본인이 작성한 퀴즈만 수정할 수 있습니다.");
        }

        if (requestDto.getQuestion() != null) {
            quiz.setQuestion(requestDto.getQuestion());
        }
        if (requestDto.getAnswer() != null) {
            quiz.setAnswer(requestDto.getAnswer());
        }
        if (requestDto.getChoice1() != null) {
            quiz.setChoice1(requestDto.getChoice1());
        }
        if (requestDto.getChoice2() != null) {
            quiz.setChoice2(requestDto.getChoice2());
        }
        if (requestDto.getChoice3() != null) {
            quiz.setChoice3(requestDto.getChoice3());
        }
        if (requestDto.getChoice4() != null) {
            quiz.setChoice4(requestDto.getChoice4());
        }
        if (requestDto.getChoice5() != null) {
            quiz.setChoice5(requestDto.getChoice5());
        }

        return new QuizResponseDto(quiz.getId(), quiz.getCourse().getName(), quiz.getQuestion(), quiz.getAnswer(), quiz.getChoice1(), quiz.getChoice2(), quiz.getChoice3(), quiz.getChoice4(), quiz.getChoice5());
    }

    public void deleteQuiz(Long memberId, Long quizId) {
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new ApiException(ErrorCode.MEMBER_NOT_FOUND, "사용자를 찾을 수 없습니다."));

        Quiz quiz = quizRepository.findById(quizId)
                .orElseThrow(() -> new ApiException(ErrorCode.QNA_NOT_FOUND, "퀴즈를 찾을 수 없습니다."));

        if(!quiz.getMember().getId().equals(member.getId())) {
            throw new IllegalArgumentException("본인이 작성한 퀴즈만 삭제할 수 있습니다.");
        }

        quizRepository.delete(quiz);
    }

    public List<QuizResponseDto> getAllQuizzesByCourse(Long memberId, Long courseId) {

        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new ApiException(ErrorCode.MEMBER_NOT_FOUND, "사용자를 찾을 수 없습니다."));

        Course course = courseRepository.findById(courseId)
                .orElseThrow(() -> new ApiException(ErrorCode.COURSE_NOT_FOUND, "과목을 찾을 수 없습니다."));

        List<Quiz> quizzes = quizRepository.findByCourseId(courseId);
        return quizzes.stream()
                .map(quiz -> new QuizResponseDto(quiz.getId(), quiz.getCourse().getName(), quiz.getQuestion(), quiz.getAnswer(), quiz.getChoice1(), quiz.getChoice2(), quiz.getChoice3(), quiz.getChoice4(), quiz.getChoice5()))
                .toList();
    }

    public QuizResponseDto getQuizById(Long memberId, Long quizId) {
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new ApiException(ErrorCode.MEMBER_NOT_FOUND, "사용자를 찾을 수 없습니다."));

        Quiz quiz = quizRepository.findById(quizId)
                .orElseThrow(() -> new ApiException(ErrorCode.QNA_NOT_FOUND, "퀴즈를 찾을 수 없습니다."));

        return new QuizResponseDto(quiz.getId(), quiz.getCourse().getName(), quiz.getQuestion(), quiz.getAnswer(), quiz.getChoice1(), quiz.getChoice2(), quiz.getChoice3(), quiz.getChoice4(), quiz.getChoice5());
    }
}
