package com.matoo.board.adapter.out.persistence.post

import com.matoo.board.adapter.out.persistence.author.QMemberProfileEntity
import com.matoo.board.adapter.out.persistence.comment.QCommentEntity
import com.matoo.board.application.model.CommentView
import com.matoo.board.application.model.PostView
import com.matoo.board.application.port.out.PostReadPort
import com.matoo.core.constant.IdType
import com.matoo.core.event.dto.MemberStatus
import com.matoo.core.support.query.DateRange
import com.matoo.core.support.query.DateRangePredicates
import com.querydsl.core.types.Projections
import com.querydsl.core.types.dsl.StringPath
import com.querydsl.jpa.impl.JPAQuery
import com.querydsl.jpa.impl.JPAQueryFactory
import org.springframework.aot.hint.MemberCategory
import org.springframework.aot.hint.annotation.RegisterReflection
import org.springframework.stereotype.Component
import java.time.ZoneOffset

/**
 * Query side: reads active posts and comments as views, joining each author's nickname from the author
 * copy (`member_profiles`, active members only). Dates are UTC days; projection targets are registered for
 * the native image.
 */
@RegisterReflection(
    classes = [PostView::class, CommentView::class],
    memberCategories = [MemberCategory.INVOKE_PUBLIC_CONSTRUCTORS],
)
@Component
class PostQueryDslAdapter(
    private val queryFactory: JPAQueryFactory,
) : PostReadPort {
    private val post = QPostEntity.postEntity
    private val comment = QCommentEntity.commentEntity
    private val author = QMemberProfileEntity.memberProfileEntity

    private val postView =
        Projections.constructor(
            PostView::class.java,
            post.postId,
            post.userId,
            author.nickname,
            post.title,
            post.content,
            post.createdAt,
        )

    private val commentView =
        Projections.constructor(
            CommentView::class.java,
            comment.commentId,
            comment.postId,
            comment.userId,
            author.nickname,
            comment.content,
            comment.createdAt,
        )

    private fun posts(): JPAQuery<PostView> =
        queryFactory
            .select(postView)
            .from(post)
            .leftJoin(author)
            .on(authorOf(post.userId))
            .where(post.deletedAt.isNull)

    private fun comments(): JPAQuery<CommentView> =
        queryFactory
            .select(commentView)
            .from(comment)
            .leftJoin(author)
            .on(authorOf(comment.userId))
            .where(comment.deletedAt.isNull)

    private fun authorOf(userId: StringPath) = author.userId.eq(userId).and(author.status.eq(MemberStatus.ACTIVE.value))

    override fun findPost(postId: IdType): PostView? = posts().where(post.postId.eq(postId)).fetchOne()

    override fun postExists(postId: IdType): Boolean =
        queryFactory
            .selectOne()
            .from(post)
            .where(post.postId.eq(postId), post.deletedAt.isNull)
            .fetchFirst() != null

    // Newest first; the id breaks ties so pages never overlap.
    override fun findPosts(
        limit: Int,
        offset: Long,
        createdAt: DateRange?,
    ): List<PostView> =
        posts()
            .where(DateRangePredicates.within(post.createdAt, createdAt, ZoneOffset.UTC))
            .orderBy(post.createdAt.desc(), post.postId.desc())
            .offset(offset)
            .limit(limit.toLong())
            .fetch()

    override fun countPosts(createdAt: DateRange?): Long =
        queryFactory
            .select(post.postId.count())
            .from(post)
            .where(post.deletedAt.isNull, DateRangePredicates.within(post.createdAt, createdAt, ZoneOffset.UTC))
            .fetchOne() ?: 0L

    // One statement: the inner join hides a comment whose post was deleted.
    override fun findComment(commentId: IdType): CommentView? =
        comments()
            .innerJoin(post)
            .on(post.postId.eq(comment.postId), post.deletedAt.isNull)
            .where(comment.commentId.eq(commentId))
            .fetchOne()

    override fun findComments(
        postId: IdType,
        limit: Int,
        offset: Long,
    ): List<CommentView> =
        comments()
            .where(comment.postId.eq(postId))
            .orderBy(comment.createdAt.asc(), comment.commentId.asc())
            .offset(offset)
            .limit(limit.toLong())
            .fetch()

    override fun countComments(postId: IdType): Long =
        queryFactory
            .select(comment.commentId.count())
            .from(comment)
            .where(comment.postId.eq(postId), comment.deletedAt.isNull)
            .fetchOne() ?: 0L

    override fun findPostsByIds(ids: Collection<IdType>): List<PostView> =
        if (ids.isEmpty()) emptyList() else posts().where(post.postId.`in`(ids)).fetch()

    override fun findPostsAfter(
        after: IdType?,
        limit: Int,
    ): List<PostView> =
        posts()
            .where(after?.let { post.postId.gt(it) })
            .orderBy(post.postId.asc())
            .limit(limit.toLong())
            .fetch()
}
