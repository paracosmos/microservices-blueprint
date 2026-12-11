package com.matoo.board.adapter.out.persistence.post

import com.matoo.board.adapter.out.persistence.comment.QCommentEntity
import com.matoo.board.application.port.out.PostReadPort
import com.matoo.board.domain.model.Comment
import com.matoo.board.domain.model.Post
import com.matoo.core.constant.IdType
import com.matoo.core.support.query.DateRange
import com.matoo.core.support.query.DateRangePredicates
import com.querydsl.core.types.Projections
import com.querydsl.jpa.impl.JPAQueryFactory
import org.springframework.aot.hint.MemberCategory
import org.springframework.aot.hint.annotation.RegisterReflection
import org.springframework.stereotype.Component
import java.time.ZoneOffset

/** Reads active posts and comments; dates are UTC days, and projection targets are registered for the native image. */
@RegisterReflection(
    classes = [Post::class, Comment::class],
    memberCategories = [MemberCategory.INVOKE_PUBLIC_CONSTRUCTORS],
)
@Component
class PostQueryDslAdapter(
    private val queryFactory: JPAQueryFactory,
) : PostReadPort {
    private val post = QPostEntity.postEntity
    private val comment = QCommentEntity.commentEntity

    private val postProjection =
        Projections.constructor(
            Post::class.java,
            post.postId,
            post.userId,
            post.title,
            post.content,
            post.createdAt,
            post.updatedAt,
        )

    private val commentProjection =
        Projections.constructor(
            Comment::class.java,
            comment.commentId,
            comment.postId,
            comment.userId,
            comment.content,
            comment.createdAt,
            comment.updatedAt,
        )

    override fun findPost(postId: IdType): Post? =
        queryFactory
            .select(postProjection)
            .from(post)
            .where(post.postId.eq(postId), post.deletedAt.isNull)
            .fetchOne()

    // Newest first; the id breaks ties so pages never overlap.
    override fun findPosts(
        limit: Int,
        offset: Long,
        createdAt: DateRange?,
    ): List<Post> =
        queryFactory
            .select(postProjection)
            .from(post)
            .where(post.deletedAt.isNull, DateRangePredicates.within(post.createdAt, createdAt, ZoneOffset.UTC))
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

    override fun findComments(
        postId: IdType,
        limit: Int,
        offset: Long,
    ): List<Comment> =
        queryFactory
            .select(commentProjection)
            .from(comment)
            .where(comment.postId.eq(postId), comment.deletedAt.isNull)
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

    override fun findPostsByIds(ids: Collection<IdType>): List<Post> =
        if (ids.isEmpty()) {
            emptyList()
        } else {
            queryFactory
                .select(postProjection)
                .from(post)
                .where(post.postId.`in`(ids), post.deletedAt.isNull)
                .fetch()
        }

    override fun findPostsAfter(
        after: IdType?,
        limit: Int,
    ): List<Post> =
        queryFactory
            .select(postProjection)
            .from(post)
            .where(post.deletedAt.isNull, after?.let { post.postId.gt(it) })
            .orderBy(post.postId.asc())
            .limit(limit.toLong())
            .fetch()
}
